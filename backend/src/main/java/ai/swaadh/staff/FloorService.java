package ai.swaadh.staff;

import ai.swaadh.common.Tenant;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.ChangeRequest;
import ai.swaadh.model.ChangeRequestRepository;
import ai.swaadh.model.CustomerOrder;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.OrderItem;
import ai.swaadh.model.OrderItemStatus;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.Payment;
import ai.swaadh.model.PaymentRepository;
import ai.swaadh.model.Preference;
import ai.swaadh.model.Role;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;
import ai.swaadh.ordering.Billing;
import ai.swaadh.ordering.OrderService;

/** Serving orders and taking payment. */
@Service
class FloorService {
    record ToServe(long id, int table, Instant readyAt, boolean alcohol, List<Line> items) {}
    record Line(String name, int quantity, List<Preference> preferences, String note, boolean alcohol) {}

    private final CustomerOrderRepository orders;
    private final TableSessionRepository sessions;
    private final DiningTableRepository tables;
    private final OrderService orderService;
    private final ChangeRequestRepository changes;
    private final PaymentRepository payments;
    private final Billing billing;
    private final LiveUpdates live;

    FloorService(CustomerOrderRepository orders, TableSessionRepository sessions, DiningTableRepository tables,
            OrderService orderService, ChangeRequestRepository changes, PaymentRepository payments, Billing billing,
            LiveUpdates live) {
        this.orders = orders;
        this.sessions = sessions;
        this.tables = tables;
        this.orderService = orderService;
        this.changes = changes;
        this.payments = payments;
        this.billing = billing;
        this.live = live;
    }

    @Transactional(readOnly = true)
    List<ToServe> readyToServe() {
        List<CustomerOrder> ready = orders.findByStatusInOrderByPlacedAt(List.of(OrderStatus.READY));
        List<OrderItem> items = orderService.itemsOf(ready);
        Map<Long, Integer> tableNumbers = tables.findByRestaurantId(Tenant.id()).stream().collect(Collectors.toMap(t -> t.id, t -> t.number));
        Map<Long, Integer> tableOf = sessions.findAllById(ready.stream().map(o -> o.sessionId).distinct().toList()).stream()
                .filter(s -> tableNumbers.containsKey(s.tableId))
                .collect(Collectors.toMap(s -> s.id, s -> tableNumbers.get(s.tableId)));
        ready = ready.stream().filter(o -> tableOf.containsKey(o.sessionId)).toList();
        return ready.stream().map(order -> {
            List<Line> lines = items.stream()
                    .filter(item -> item.orderId == order.id && item.status == OrderItemStatus.ACTIVE)
                    .map(item -> new Line(item.dishName, item.quantity, item.preferences, item.note, item.alcohol)).toList();
            return new ToServe(order.id, tableOf.get(order.sessionId), order.readyAt,
                    lines.stream().anyMatch(Line::alcohol), lines);
        }).toList();
    }

    /** Orders with alcohol can only be marked served once staff confirm they checked ID. */
    @Transactional
    void serve(long orderId, boolean idChecked) {
        long sessionId = orders.findSessionId(orderId).orElseThrow(() -> Problem.notFound("There is no such order."));
        TableSession session = sessions.lock(sessionId).orElseThrow();
        CustomerOrder order = orders.findById(orderId).orElseThrow();
        if (order.status != OrderStatus.READY) {
            throw Problem.conflict("wrong_status", "This order isn't waiting to be served.");
        }
        List<OrderItem> items = orderService.itemsOf(List.of(order));
        boolean alcohol = items.stream().anyMatch(item -> item.status == OrderItemStatus.ACTIVE && item.alcohol);
        if (alcohol && !idChecked) {
            throw Problem.conflict("id_check", "This order has alcohol. Check the guest's ID first.");
        }
        order.status = OrderStatus.SERVED;
        order.servedAt = Instant.now();
        order.idChecked = alcohol;
        for (ChangeRequest open : changes.findByOpenItemIdIn(items.stream().map(item -> item.id).toList())) {
            open.status = ChangeRequest.Status.EXPIRED;
            open.decidedAt = Instant.now();
            open.openItemId = null;
        }
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.KITCHEN, LiveUpdates.STAFF);
    }

    /** A payment can't exceed what is owed, and a refund can't exceed what was overpaid, so a double tap can't charge twice. */
    @Transactional
    void record(long tableId, Payment.Kind kind, Payment.Method method, long amountPaise, Role by) {
        if (kind == null || method == null) {
            throw Problem.invalid("Choose cash, card or UPI.");
        }
        long sessionId = sessions.findOpenId(tableId).orElseThrow(() -> Problem.conflict("table_closed", "This table isn't open."));
        TableSession session = sessions.lock(sessionId).orElseThrow();
        long due = billing.account(session.id).duePaise();
        long limit = kind == Payment.Kind.PAYMENT ? due : -due;
        if (limit <= 0) {
            throw Problem.conflict("nothing_due", kind == Payment.Kind.PAYMENT ? "Nothing is owed." : "No refund is owed.");
        }
        if (amountPaise < 1 || amountPaise > limit) {
            throw Problem.invalid("Enter an amount up to the " + (kind == Payment.Kind.PAYMENT ? "amount owed." : "refund owed."));
        }
        Payment payment = new Payment();
        payment.sessionId = session.id;
        payment.kind = kind;
        payment.method = method;
        payment.amountPaise = amountPaise;
        payment.recordedAt = Instant.now();
        payment.recordedBy = by;
        payments.save(payment);
        live.changed(LiveUpdates.table(tableId), LiveUpdates.STAFF);
    }
}
