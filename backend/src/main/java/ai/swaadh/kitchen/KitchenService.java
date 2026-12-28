package ai.swaadh.kitchen;

import ai.swaadh.common.Tenant;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.ChangeRequest;
import ai.swaadh.model.ReturnRequest;
import ai.swaadh.model.CustomerOrder;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.OrderItem;
import ai.swaadh.model.OrderItemStatus;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.Preference;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;
import ai.swaadh.ordering.ChangeService;
import ai.swaadh.ordering.OrderService;

/** What the cook sees, and moving an order from new to cooking to ready. */
@Service
class KitchenService {
    private static final int MAX_MINUTES = 180;

    record Board(Instant serverTime, List<Ticket> tickets) {}
    /** reason is REMAKE or EXCHANGE when staff sent it after a problem with a served dish. */
    record Ticket(long id, int table, OrderStatus status, Instant placedAt, Instant dueAt, Instant readyAt,
            int suggestedMinutes, ReturnRequest.Kind reason, List<Line> items) {}
    record Line(long id, String name, int quantity, List<Preference> preferences, String note, boolean cancelled,
            Request request) {}
    record Request(long id, ChangeRequest.Kind kind, int quantity, List<Preference> preferences, String note) {}

    private final CustomerOrderRepository orders;
    private final TableSessionRepository sessions;
    private final DiningTableRepository tables;
    private final DishRepository dishes;
    private final OrderService orderService;
    private final ChangeService changes;
    private final LiveUpdates live;

    KitchenService(CustomerOrderRepository orders, TableSessionRepository sessions, DiningTableRepository tables,
            DishRepository dishes, OrderService orderService, ChangeService changes, LiveUpdates live) {
        this.orders = orders;
        this.sessions = sessions;
        this.tables = tables;
        this.dishes = dishes;
        this.orderService = orderService;
        this.changes = changes;
        this.live = live;
    }

    @Transactional(readOnly = true)
    Board board() {
        Map<Long, Integer> tableNumbers = tables.findByRestaurantId(Tenant.id()).stream()
                .collect(Collectors.toMap(table -> table.id, table -> table.number));
        List<CustomerOrder> all = orders.findByStatusInOrderByPlacedAt(
                List.of(OrderStatus.NEW, OrderStatus.COOKING, OrderStatus.READY));
        Map<Long, Integer> bySession = sessions.findAllById(all.stream().map(order -> order.sessionId).distinct().toList())
                .stream().filter(session -> tableNumbers.containsKey(session.tableId))
                .collect(Collectors.toMap(session -> session.id, session -> tableNumbers.get(session.tableId)));
        List<CustomerOrder> open = all.stream().filter(order -> bySession.containsKey(order.sessionId)).toList();
        List<OrderItem> items = orderService.itemsOf(open);
        Map<Long, ChangeRequest> requests = changes.latestFor(items);
        Map<Long, Integer> prepMinutes = dishes.findAllById(items.stream().map(item -> item.dishId).distinct().toList())
                .stream().collect(Collectors.toMap((Dish dish) -> dish.id, dish -> dish.prepMinutes));

        return new Board(Instant.now(), open.stream().map(order -> {
            List<OrderItem> own = items.stream().filter(item -> item.orderId == order.id).toList();
            int suggested = own.stream().filter(item -> item.status == OrderItemStatus.ACTIVE)
                    .mapToInt(item -> prepMinutes.get(item.dishId)).max().orElse(0);
            return new Ticket(order.id, bySession.get(order.sessionId), order.status, order.placedAt, order.dueAt,
                    order.readyAt, Math.max(1, Math.min(suggested, MAX_MINUTES)), order.reason,
                    own.stream().map(item -> line(item, requests.get(item.id))).toList());
        }).toList());
    }

    private static Line line(OrderItem item, ChangeRequest latest) {
        Request request = latest == null || latest.status != ChangeRequest.Status.PENDING ? null
                : new Request(latest.id, latest.kind, latest.quantity, latest.preferences, latest.note);
        return new Line(item.id, item.dishName, item.quantity, item.preferences, item.note,
                item.status == OrderItemStatus.CANCELLED, request);
    }

    @Transactional
    void start(long orderId, int minutes) {
        if (minutes < 1 || minutes > MAX_MINUTES) {
            throw Problem.invalid("Choose between 1 and " + MAX_MINUTES + " minutes.");
        }
        Locked locked = lock(orderId, OrderStatus.NEW, "This order has already been started or cancelled.");
        locked.order.status = OrderStatus.COOKING;
        locked.order.startedAt = Instant.now();
        locked.order.dueAt = locked.order.startedAt.plus(Duration.ofMinutes(minutes));
        announce(locked);
    }

    /** Adding time to a late order counts from now, so the guest always sees a time that can still be met. */
    @Transactional
    void adjust(long orderId, int minutes) {
        if (minutes == 0 || Math.abs(minutes) > 60) {
            throw Problem.invalid("Add or remove up to 60 minutes at a time.");
        }
        Locked locked = lock(orderId, OrderStatus.COOKING, "This order isn't cooking.");
        Instant now = Instant.now();
        Instant due = locked.order.dueAt;
        if (minutes < 0 && !due.isAfter(now)) {
            throw Problem.conflict("late", "This order is already late.");
        }
        Instant changed = (due.isBefore(now) ? now : due).plus(Duration.ofMinutes(minutes));
        Instant soonest = now.plus(Duration.ofMinutes(1));
        Instant latest = now.plus(Duration.ofMinutes(MAX_MINUTES));
        if (minutes < 0 && changed.isBefore(soonest)) {
            changed = due.isBefore(soonest) ? due : soonest;
        }
        locked.order.dueAt = changed.isAfter(latest) ? latest : changed;
        announce(locked);
    }

    @Transactional
    void ready(long orderId) {
        Locked locked = lock(orderId, OrderStatus.COOKING, "This order isn't cooking.");
        locked.order.status = OrderStatus.READY;
        locked.order.readyAt = Instant.now();
        announce(locked);
    }

    /** Undoes a mistaken tap on Ready. */
    @Transactional
    void backToCooking(long orderId) {
        Locked locked = lock(orderId, OrderStatus.READY, "This order is no longer waiting to be served.");
        locked.order.status = OrderStatus.COOKING;
        locked.order.readyAt = null;
        announce(locked);
    }

    private record Locked(TableSession session, CustomerOrder order) {}

    /** Locks the visit first, so a guest's cancellation and the cook's tap can't cross. */
    private Locked lock(long orderId, OrderStatus expected, String otherwise) {
        long sessionId = orders.findSessionId(orderId).orElseThrow(() -> Problem.notFound("There is no such order."));
        TableSession session = sessions.lock(sessionId).orElseThrow();
        CustomerOrder order = orders.findById(orderId).orElseThrow();
        if (order.status != expected) {
            throw Problem.conflict("wrong_status", otherwise);
        }
        return new Locked(session, order);
    }

    private void announce(Locked locked) {
        live.changed(LiveUpdates.table(locked.session.tableId), LiveUpdates.KITCHEN, LiveUpdates.STAFF);
    }
}
