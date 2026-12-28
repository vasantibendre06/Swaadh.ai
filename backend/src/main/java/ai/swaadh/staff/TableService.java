package ai.swaadh.staff;

import ai.swaadh.common.Tenant;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.assistance.AssistanceService;
import ai.swaadh.ordering.ReturnService;
import ai.swaadh.model.CartItemRepository;
import ai.swaadh.model.CustomerOrder;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.GuestRepository;
import ai.swaadh.model.OrderItem;
import ai.swaadh.model.OrderItemStatus;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.Payment;
import ai.swaadh.model.PaymentRepository;
import ai.swaadh.model.Preference;
import ai.swaadh.model.ServiceRequest;
import ai.swaadh.model.ServiceRequestRepository;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;
import ai.swaadh.ordering.Bill;
import ai.swaadh.ordering.Billing;
import ai.swaadh.ordering.OrderService;

@Service
class TableService {
    record TableView(long id, int number, boolean open, Instant openedAt, int phones, int orders, long totalPaise,
            long duePaise, int requests, int ready, String guestUrl) {}
    record Detail(long id, int number, Instant openedAt, int phones, List<OrderView> orders, Bill bill, long paidPaise,
            long duePaise, List<PaymentView> payments) {}
    record OrderView(long id, OrderStatus status, Instant placedAt, List<LineView> items) {}
    record LineView(String name, int quantity, long unitPricePaise, List<Preference> preferences, String note,
            boolean cancelled) {}
    record PaymentView(Payment.Kind kind, Payment.Method method, long amountPaise, Instant recordedAt) {}

    private final DiningTableRepository tables;
    private final TableSessionRepository sessions;
    private final GuestRepository guests;
    private final CartItemRepository cart;
    private final CustomerOrderRepository orders;
    private final OrderService orderService;
    private final Billing billing;
    private final PaymentRepository payments;
    private final ServiceRequestRepository requests;
    private final AssistanceService assistance;
    private final ReturnService returns;
    private final LiveUpdates live;

    TableService(DiningTableRepository tables, TableSessionRepository sessions, GuestRepository guests,
            CartItemRepository cart, CustomerOrderRepository orders, OrderService orderService, Billing billing,
            PaymentRepository payments, ServiceRequestRepository requests, AssistanceService assistance, ReturnService returns,
            LiveUpdates live) {
        this.tables = tables;
        this.sessions = sessions;
        this.guests = guests;
        this.cart = cart;
        this.orders = orders;
        this.orderService = orderService;
        this.billing = billing;
        this.payments = payments;
        this.requests = requests;
        this.assistance = assistance;
        this.returns = returns;
        this.live = live;
    }

    @Transactional(readOnly = true)
    List<TableView> all(String baseUrl) {
        Map<Long, TableSession> open = sessions.findByOpenTableIdNotNull().stream()
                .collect(Collectors.toMap(session -> session.tableId, Function.identity()));
        return tables.findByRestaurantIdOrderByNumber(Tenant.id()).stream().map(table -> {
            String url = baseUrl + "/t/" + table.qrToken;
            TableSession session = open.get(table.id);
            if (session == null) {
                return new TableView(table.id, table.number, false, null, 0, 0, 0, 0, 0, 0, url);
            }
            List<CustomerOrder> placed = orders.findBySessionIdOrderById(session.id);
            Billing.Account account = billing.account(session.id);
            int asking = (int) requests.findBySessionIdOrderById(session.id).stream()
                    .filter(r -> r.status != ServiceRequest.Status.DONE).count();
            int ready = (int) placed.stream().filter(o -> o.status == OrderStatus.READY).count();
            int counted = (int) placed.stream().filter(o -> o.status != OrderStatus.CANCELLED).count();
            return new TableView(table.id, table.number, true, session.openedAt, guests.countBySessionId(session.id),
                    counted, account.bill().totalPaise(), account.duePaise(), asking, ready, url);
        }).toList();
    }

    @Transactional(readOnly = true)
    Detail detail(long tableId) {
        int number = tables.findById(tableId).orElseThrow(() -> Problem.notFound("There is no such table.")).number;
        long sessionId = sessions.findOpenId(tableId).orElseThrow(TableService::notOpen);
        TableSession session = sessions.findById(sessionId).orElseThrow();
        List<CustomerOrder> placed = orders.findBySessionIdOrderById(sessionId);
        List<OrderItem> items = orderService.itemsOf(placed);
        List<OrderView> orderViews = placed.stream().map(order -> new OrderView(order.id, order.status, order.placedAt,
                items.stream().filter(item -> item.orderId == order.id).map(item -> new LineView(item.dishName,
                        item.quantity, item.unitPricePaise, item.preferences, item.note,
                        item.status == OrderItemStatus.CANCELLED)).toList())).toList();
        List<Payment> paid = payments.findBySessionIdOrderById(sessionId);
        Billing.Account account = billing.account(sessionId);
        return new Detail(tableId, number, session.openedAt, guests.countBySessionId(sessionId), orderViews,
                account.bill(), account.paidPaise(), account.duePaise(),
                paid.stream().map(p -> new PaymentView(p.kind, p.method, p.amountPaise, p.recordedAt)).toList());
    }

    @Transactional
    void open(long tableId) {
        if (!tables.existsById(tableId)) {
            throw Problem.notFound("There is no such table.");
        }
        if (sessions.findOpenId(tableId).isPresent()) {
            throw alreadyOpen();
        }
        TableSession session = new TableSession();
        session.tableId = tableId;
        session.openTableId = tableId;
        session.openedAt = Instant.now();
        session.cartVersion = 1;
        try {
            sessions.saveAndFlush(session);
        } catch (DataIntegrityViolationException e) {
            throw alreadyOpen(); // Someone else opened it at the same moment.
        }
        live.changed(LiveUpdates.table(tableId), LiveUpdates.STAFF);
    }

    @Transactional
    void close(long tableId) {
        long sessionId = sessions.findOpenId(tableId).orElseThrow(TableService::notOpen);
        TableSession session = sessions.lock(sessionId).orElseThrow(TableService::notOpen);
        if (session.closedAt != null) {
            throw notOpen();
        }
        boolean inProgress = orders.findBySessionIdOrderById(sessionId).stream().anyMatch(o -> o.status == OrderStatus.NEW
                || o.status == OrderStatus.COOKING || o.status == OrderStatus.READY);
        if (inProgress) {
            throw Problem.conflict("in_progress", "This table still has orders being cooked or waiting to be served.");
        }
        if (returns.anyOpen(sessionId)) {
            throw Problem.conflict("returns_open", "Answer this table's return or remake request first.");
        }
        long due = billing.account(sessionId).duePaise();
        if (due > 0) {
            throw Problem.conflict("unpaid", "This table has an unpaid bill.");
        }
        if (due < 0) {
            throw Problem.conflict("refund_due", "This table is owed a refund.");
        }
        cart.deleteBySessionId(sessionId);
        assistance.finishAll(sessionId);
        session.closedAt = Instant.now();
        session.openTableId = null;
        live.changed(LiveUpdates.table(tableId), LiveUpdates.STAFF);
    }

    private static Problem alreadyOpen() {
        return Problem.conflict("already_open", "This table is already open.");
    }

    private static Problem notOpen() {
        return Problem.conflict("table_closed", "This table isn't open.");
    }
}
