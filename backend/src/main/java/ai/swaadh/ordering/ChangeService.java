package ai.swaadh.ordering;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.ChangeRequest;
import ai.swaadh.model.ChangeRequest.Kind;
import ai.swaadh.model.ChangeRequest.Status;
import ai.swaadh.model.ChangeRequestRepository;
import ai.swaadh.model.CustomerOrder;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.OrderItem;
import ai.swaadh.model.OrderItemRepository;
import ai.swaadh.model.OrderItemStatus;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.Preference;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;

/**
 * Changing or cancelling a dish that has been ordered. Before cooking starts anything can change, at once.
 * Once cooking has started the dish can't be cancelled or made fewer, and nothing already asked for can be
 * taken away: the guest can only add to it (another option or more to the note), and the kitchen decides.
 */
@Service
public class ChangeService {
    public enum Outcome { DONE, ASKED_KITCHEN }

    private final TableSessionRepository sessions;
    private final CustomerOrderRepository orders;
    private final OrderItemRepository items;
    private final ChangeRequestRepository requests;
    private final DishRepository dishes;
    private final LiveUpdates live;

    ChangeService(TableSessionRepository sessions, CustomerOrderRepository orders, OrderItemRepository items,
            ChangeRequestRepository requests, DishRepository dishes, LiveUpdates live) {
        this.sessions = sessions;
        this.orders = orders;
        this.items = items;
        this.requests = requests;
        this.dishes = dishes;
        this.live = live;
    }

    /** Can lower the quantity but not raise it: more of a dish is a new order, at today's price and stock. */
    @Transactional
    public Outcome change(Visit visit, long itemId, int quantity, List<Preference> wanted, String noteText) {
        TableSession session = OrderService.lockOpen(sessions, visit);
        OrderItem item = changeable(session, itemId);
        if (quantity < 1 || quantity > item.quantity) {
            throw Problem.invalid("You can lower the quantity here. To get more, add the dish from the menu.");
        }
        List<Preference> preferences = CartService.checkPreferences(dishes.findById(item.dishId).orElseThrow(), wanted);
        String note = CartService.checkNote(noteText);
        if (quantity == item.quantity && preferences.equals(item.preferences) && note.equals(item.note)) {
            throw Problem.invalid("Nothing has changed.");
        }
        if (cookingStarted(item)) {
            if (quantity != item.quantity) {
                throw Problem.conflict("cooking_started",
                        "This dish is already being cooked, so the quantity can't change. You can still add a request for the kitchen.");
            }
            if (!preferences.containsAll(item.preferences) || !note.startsWith(item.note)) {
                throw Problem.conflict("cooking_started",
                        "This dish is already being cooked, so you can only add to it, not take anything away.");
            }
        }
        return apply(session, visit, item, Kind.CHANGE, quantity, preferences, note);
    }

    @Transactional
    public Outcome cancel(Visit visit, long itemId) {
        TableSession session = OrderService.lockOpen(sessions, visit);
        OrderItem item = changeable(session, itemId);
        if (cookingStarted(item)) {
            throw Problem.conflict("cooking_started",
                    "This dish is already being cooked, so it can't be cancelled. You can still add a request for the kitchen, like extra chutney.");
        }
        return apply(session, visit, item, Kind.CANCEL, item.quantity, item.preferences, item.note);
    }

    /** The kitchen's answer. */
    @Transactional
    public void decide(long requestId, boolean accept) {
        long sessionId = orders.findSessionIdOfRequest(requestId)
                .orElseThrow(() -> Problem.notFound("That request no longer exists."));
        TableSession session = sessions.lock(sessionId).orElseThrow();
        ChangeRequest request = requests.findById(requestId).orElseThrow();
        if (request.status != Status.PENDING) {
            throw Problem.conflict("already_decided", "That request has already been answered.");
        }
        OrderItem item = items.findById(request.orderItemId).orElseThrow();
        CustomerOrder order = orders.findById(item.orderId).orElseThrow();
        if (accept && order.status != OrderStatus.COOKING && order.status != OrderStatus.READY) {
            throw Problem.conflict("too_late", "This order has already been served.");
        }
        request.status = accept ? Status.ACCEPTED : Status.DECLINED;
        request.decidedAt = Instant.now();
        request.openItemId = null;
        if (accept) {
            update(order, item, request.kind, request.quantity, request.preferences, request.note);
        }
        announce(session);
    }

    /** The newest request for each dish that has one. */
    public Map<Long, ChangeRequest> latestFor(List<OrderItem> list) {
        return list.isEmpty() ? Map.of()
                : requests.findByOrderItemIdInOrderById(list.stream().map(item -> item.id).toList()).stream()
                        .collect(Collectors.toMap(request -> request.orderItemId, Function.identity(), (old, newer) -> newer));
    }

    private Outcome apply(TableSession session, Visit visit, OrderItem item, Kind kind, int quantity,
            List<Preference> preferences, String note) {
        CustomerOrder order = orders.findById(item.orderId).orElseThrow();
        Outcome outcome;
        if (order.status == OrderStatus.NEW) {
            update(order, item, kind, quantity, preferences, note);
            outcome = Outcome.DONE;
        } else {
            ChangeRequest request = new ChangeRequest();
            request.orderItemId = item.id;
            request.openItemId = item.id;
            request.guestId = visit.guestId();
            request.kind = kind;
            request.quantity = quantity;
            request.preferences = preferences;
            request.note = note;
            request.status = Status.PENDING;
            request.createdAt = Instant.now();
            requests.save(request);
            outcome = Outcome.ASKED_KITCHEN;
        }
        announce(session);
        return outcome;
    }

    private void update(CustomerOrder order, OrderItem item, Kind kind, int quantity, List<Preference> preferences,
            String note) {
        if (kind == Kind.CHANGE) {
            item.quantity = quantity;
            item.preferences = preferences;
            item.note = note;
            return;
        }
        item.status = OrderItemStatus.CANCELLED;
        boolean nothingLeft = items.findByOrderIdInOrderById(List.of(order.id)).stream()
                .noneMatch(other -> other.status == OrderItemStatus.ACTIVE);
        if (nothingLeft) {
            order.status = OrderStatus.CANCELLED;
        }
    }

    private boolean cookingStarted(OrderItem item) {
        return orders.findById(item.orderId).orElseThrow().status != OrderStatus.NEW;
    }

    /** Finds a dish on this table only, in a state where it can still be changed. */
    private OrderItem changeable(TableSession session, long itemId) {
        OrderItem item = items.findById(itemId).orElse(null);
        CustomerOrder order = item == null ? null : orders.findById(item.orderId).orElseThrow();
        if (order == null || order.sessionId != session.id) {
            throw Problem.notFound("That dish isn't in your table's orders.");
        }
        if (item.status == OrderItemStatus.CANCELLED) {
            throw Problem.conflict("cancelled", "That dish has already been cancelled.");
        }
        if (order.status == OrderStatus.SERVED) {
            throw Problem.conflict("too_late", "That dish has been served. Please ask a member of staff.");
        }
        if (requests.existsByOpenItemId(itemId)) {
            throw Problem.conflict("already_asked", "The kitchen hasn't answered your last request for this dish yet.");
        }
        return item;
    }

    private void announce(TableSession session) {
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.KITCHEN, LiveUpdates.STAFF);
    }
}
