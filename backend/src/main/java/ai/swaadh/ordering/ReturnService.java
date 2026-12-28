package ai.swaadh.ordering;

import ai.swaadh.common.Tenant;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.config.AppSettings;
import ai.swaadh.model.CustomerOrder;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.GuestRepository;
import ai.swaadh.model.OrderItem;
import ai.swaadh.model.OrderItemRepository;
import ai.swaadh.model.OrderItemStatus;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.ReturnRequest;
import ai.swaadh.model.ReturnRequest.Kind;
import ai.swaadh.model.ReturnRequest.Status;
import ai.swaadh.model.ReturnRequestRepository;
import ai.swaadh.model.Role;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;

/**
 * Problems with a dish after it was served: return it, have it remade, or exchange it. Guests ask, staff decide.
 * The server, never the guest or the AI, works out what comes off the bill.
 */
@Service
public class ReturnService {
    private final ai.swaadh.restaurant.RestaurantService restaurants;
    private static final int MAX_REASON = 300;
    private static final int MAX_REPLY = 200;

    public record StaffView(long id, int table, int guest, Kind kind, int quantity, String dish, long unitPricePaise,
            String exchangeFor, Long exchangePricePaise, String reason, Instant createdAt) {}

    private final TableSessionRepository sessions;
    private final CustomerOrderRepository orders;
    private final OrderItemRepository items;
    private final ReturnRequestRepository requests;
    private final DishRepository dishes;
    private final DiningTableRepository tables;
    private final GuestRepository guests;
    private final AppSettings settings;
    private final LiveUpdates live;

    ReturnService(TableSessionRepository sessions, CustomerOrderRepository orders, OrderItemRepository items,
            ReturnRequestRepository requests, DishRepository dishes, DiningTableRepository tables, GuestRepository guests,
            AppSettings settings, LiveUpdates live, ai.swaadh.restaurant.RestaurantService restaurants) {
        this.restaurants = restaurants;
        this.sessions = sessions;
        this.orders = orders;
        this.items = items;
        this.requests = requests;
        this.dishes = dishes;
        this.tables = tables;
        this.guests = guests;
        this.settings = settings;
        this.live = live;
    }

    @Transactional
    public long ask(Visit visit, long itemId, Kind kind, int quantity, Long exchangeDishId, String reasonText) {
        TableSession session = OrderService.lockOpen(sessions, visit);
        if (kind == null) {
            throw Problem.invalid("Choose return, remake or exchange.");
        }
        OrderItem item = items.findById(itemId).orElse(null);
        CustomerOrder order = item == null ? null : orders.findById(item.orderId).orElseThrow();
        if (order == null || order.sessionId != session.id) {
            throw Problem.notFound("That dish isn't in your table's orders.");
        }
        if (item.status != OrderItemStatus.ACTIVE) {
            throw Problem.conflict("not_active", "That dish has already been cancelled or returned.");
        }
        if (order.status != OrderStatus.SERVED) {
            throw Problem.conflict("not_served", "That dish hasn't been served yet. You can change or cancel it instead.");
        }
        if (requests.existsByOpenItemId(itemId)) {
            throw Problem.conflict("already_asked", "Staff haven't answered your last request for this dish yet.");
        }
        if (quantity < 1 || quantity > item.quantity) {
            throw Problem.invalid("Choose between 1 and " + item.quantity + ".");
        }
        String reason = reasonText == null ? "" : reasonText.strip();
        if (reason.isEmpty()) {
            throw Problem.invalid("Please tell us what was wrong.");
        }
        if (reason.length() > MAX_REASON) {
            throw Problem.invalid("Please keep it under " + MAX_REASON + " characters.");
        }
        Long exchangeFor = null;
        if (kind == Kind.EXCHANGE) {
            Dish other = exchangeDishId == null ? null : dishes.findById(exchangeDishId).filter(d -> d.restaurantId == Tenant.id()).orElse(null);
            if (other == null) {
                throw Problem.invalid("Choose the dish you'd like instead.");
            }
            if (other.id == item.dishId) {
                throw Problem.invalid("To get the same dish again, ask for a remake.");
            }
            if (!other.available) {
                throw Problem.conflict("sold_out", other.name + " is sold out.");
            }
            exchangeFor = other.id;
        }
        ReturnRequest request = new ReturnRequest();
        request.sessionId = session.id;
        request.orderItemId = item.id;
        request.openItemId = item.id;
        request.guestId = visit.guestId();
        request.kind = kind;
        request.quantity = quantity;
        request.exchangeDishId = exchangeFor;
        request.reason = reason;
        request.status = Status.OPEN;
        request.reply = "";
        request.createdAt = Instant.now();
        requests.save(request);
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.STAFF);
        return request.id;
    }

    /** Staff approve or decline. Approving a return or exchange takes the dish off the bill. */
    @Transactional
    public void decide(long id, boolean approve, String replyText, Role by) {
        String reply = replyText == null ? "" : replyText.strip();
        if (reply.length() > MAX_REPLY) {
            throw Problem.invalid("Please keep the reply under " + MAX_REPLY + " characters.");
        }
        long sessionId = requests.findSessionId(id).orElseThrow(() -> Problem.notFound("That request no longer exists."));
        TableSession session = sessions.lock(sessionId).orElseThrow();
        ReturnRequest request = requests.findById(id).orElseThrow();
        if (request.status != Status.OPEN) {
            throw Problem.conflict("already_decided", "That request has already been answered.");
        }
        boolean kitchen = false;
        if (approve) {
            OrderItem item = items.findById(request.orderItemId).orElseThrow();
            if (item.status != OrderItemStatus.ACTIVE || item.quantity < request.quantity) {
                throw Problem.conflict("not_active", "That dish has already been returned.");
            }
            switch (request.kind) {
                case RETURN -> request.valuePaise = takeOff(item, request.quantity);
                case REMAKE -> {
                    request.newOrderId = newOrder(session, request, item.dishId, item.dishName, 0, item.alcohol, item);
                    kitchen = true;
                }
                case EXCHANGE -> {
                    Dish other = dishes.findById(request.exchangeDishId).orElseThrow();
                    if (!other.available) {
                        throw Problem.conflict("sold_out", other.name + " is sold out now. Decline, or ask the guest to choose again.");
                    }
                    request.valuePaise = takeOff(item, request.quantity);
                    request.newOrderId = newOrder(session, request, other.id, other.name, other.pricePaise, other.alcohol, null);
                    kitchen = true;
                }
            }
        }
        request.status = approve ? Status.APPROVED : Status.DECLINED;
        request.reply = reply;
        request.decidedAt = Instant.now();
        request.decidedBy = by;
        request.openItemId = null;
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.STAFF);
        if (kitchen) {
            live.changed(LiveUpdates.KITCHEN);
        }
    }

    /** Marks the quantity as returned, splitting the line if only some are. Returns what came off the bill. */
    private long takeOff(OrderItem item, int quantity) {
        OrderItem returned = item;
        if (quantity < item.quantity) {
            item.quantity -= quantity;
            returned = copy(item, item.orderId, item.dishId, item.dishName, item.unitPricePaise, item.alcohol);
            returned.quantity = quantity;
        }
        returned.status = OrderItemStatus.RETURNED;
        items.save(returned);
        return Bill.of(List.of(new Bill.Line(returned.unitPricePaise, quantity, returned.taxBasisPoints))).totalPaise();
    }

    private long newOrder(TableSession session, ReturnRequest request, long dishId, String name, long pricePaise,
            boolean alcohol, OrderItem same) {
        CustomerOrder order = new CustomerOrder();
        order.sessionId = session.id;
        order.guestId = request.guestId;
        // Guests' orders count cart versions up from 0, so a negative number can never clash with one.
        order.cartVersion = -request.id;
        order.status = OrderStatus.NEW;
        order.placedAt = Instant.now();
        order.reason = request.kind;
        orders.save(order);
        OrderItem item = copy(same, order.id, dishId, name, pricePaise, alcohol);
        item.quantity = request.quantity;
        item.status = OrderItemStatus.ACTIVE;
        item.taxBasisPoints = restaurants.current().taxBasisPoints;
        items.save(item);
        return order.id;
    }

    private static OrderItem copy(OrderItem from, long orderId, long dishId, String name, long pricePaise, boolean alcohol) {
        OrderItem item = new OrderItem();
        item.orderId = orderId;
        item.dishId = dishId;
        item.dishName = name;
        item.unitPricePaise = pricePaise;
        item.alcohol = alcohol;
        item.taxBasisPoints = from == null ? 0 : from.taxBasisPoints;
        item.preferences = from == null ? List.of() : from.preferences;
        item.note = from == null ? "" : from.note;
        item.quantity = from == null ? 1 : from.quantity;
        item.status = OrderItemStatus.ACTIVE;
        return item;
    }

    /** The newest request for each dish that has one. */
    public Map<Long, ReturnRequest> latestFor(List<OrderItem> list) {
        return list.isEmpty() ? Map.of()
                : requests.findByOrderItemIdInOrderById(list.stream().map(item -> item.id).toList()).stream()
                        .collect(Collectors.toMap(request -> request.orderItemId, Function.identity(), (old, newer) -> newer));
    }

    public boolean anyOpen(long sessionId) {
        return requests.existsBySessionIdAndStatus(sessionId, Status.OPEN);
    }

    @Transactional(readOnly = true)
    public List<StaffView> open() {
        List<ReturnRequest> list = requests.findByStatusOrderByCreatedAt(Status.OPEN);
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, Integer> tableNumbers = tables.findByRestaurantId(Tenant.id()).stream().collect(Collectors.toMap(t -> t.id, t -> t.number));
        Map<Long, Integer> tableOf = sessions.findAllById(list.stream().map(r -> r.sessionId).distinct().toList()).stream()
                .filter(s -> tableNumbers.containsKey(s.tableId))
                .collect(Collectors.toMap(s -> s.id, s -> tableNumbers.get(s.tableId)));
        list = list.stream().filter(r -> tableOf.containsKey(r.sessionId)).toList();
        Map<Long, Integer> guestNumbers = guests.findAllById(list.stream().map(r -> r.guestId).distinct().toList()).stream()
                .collect(Collectors.toMap(g -> g.id, g -> g.number));
        Map<Long, OrderItem> byItem = items.findAllById(list.stream().map(r -> r.orderItemId).toList()).stream()
                .collect(Collectors.toMap(i -> i.id, Function.identity()));
        return list.stream().map(r -> {
            OrderItem item = byItem.get(r.orderItemId);
            Dish other = r.exchangeDishId == null ? null : dishes.findById(r.exchangeDishId).orElse(null);
            return new StaffView(r.id, tableOf.get(r.sessionId), guestNumbers.get(r.guestId), r.kind, r.quantity,
                    item.dishName, item.unitPricePaise, other == null ? null : other.name,
                    other == null ? null : other.pricePaise, r.reason, r.createdAt);
        }).toList();
    }
}
