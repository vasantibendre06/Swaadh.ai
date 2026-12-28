package ai.swaadh.customer;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.assistance.AssistanceService;
import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.common.Tokens;
import ai.swaadh.config.AppSettings;
import ai.swaadh.model.CartItem;
import ai.swaadh.model.CartItemRepository;
import ai.swaadh.model.CustomerOrder;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.ChangeRequest;
import ai.swaadh.model.ReturnRequest;
import ai.swaadh.feedback.FeedbackService;
import ai.swaadh.ordering.ReturnService;
import ai.swaadh.model.DiningTable;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.Guest;
import ai.swaadh.model.GuestRepository;
import ai.swaadh.model.OrderItem;
import ai.swaadh.model.OrderItemStatus;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.Preference;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;
import ai.swaadh.ordering.Bill;
import ai.swaadh.ordering.Billing;
import ai.swaadh.ordering.ChangeService;
import ai.swaadh.ordering.OrderService;
import ai.swaadh.ordering.Visit;

/** Lets a phone join its table, checks who it is, and shows it that table and no other. */
@Service
class VisitService {
    private final ai.swaadh.restaurant.RestaurantService restaurants;
    private static final int MAX_PHONES = 30;

    record State(String restaurant, int table, boolean open, Integer guest, Cart cart, List<Order> orders, Bill bill,
            Long paidPaise, Long duePaise, List<AssistanceService.GuestView> requests,
            List<FeedbackService.GuestComplaint> complaints, FeedbackService.RatingState rating,
            PastVisit pastVisit, Instant serverTime) {}
    /** A visit staff closed in the last few hours: what this phone's table had and paid, and its rating. */
    record PastVisit(List<ReceiptLine> items, Bill bill, long paidPaise, FeedbackService.RatingState rating) {}
    record ReceiptLine(String name, int quantity, long totalPaise) {}
    record Cart(long version, List<CartLine> lines, Bill bill) {}
    record CartLine(long id, long dishId, String name, long unitPricePaise, int quantity, List<Preference> preferences,
            String note, int addedBy, boolean available) {}
    record Order(long id, OrderStatus status, Instant placedAt, Instant dueAt, ReturnRequest.Kind reason,
            List<OrderLine> items) {}
    /** The latest return, remake or exchange request for a served dish. */
    record AfterService(ReturnRequest.Kind kind, ReturnRequest.Status status, int quantity, String reply) {}
    /** request is the state of the latest change or cancel request for this dish, if there was one. */
    record OrderLine(long id, long dishId, String name, long unitPricePaise, int quantity, List<Preference> preferences,
            String note, OrderItemStatus status, ChangeRequest.Status request, AfterService afterService) {}
    /** A phone whose visit staff have closed, so it can still rate it. */
    record Past(long sessionId, long guestId) {}

    private final AppSettings settings;
    private final DiningTableRepository tables;
    private final TableSessionRepository sessions;
    private final GuestRepository guests;
    private final CartItemRepository cart;
    private final CustomerOrderRepository orders;
    private final OrderService orderService;
    private final ChangeService changes;
    private final Billing billing;
    private final AssistanceService assistance;
    private final ReturnService returns;
    private final FeedbackService feedback;
    private final LiveUpdates live;

    VisitService(AppSettings settings, DiningTableRepository tables, TableSessionRepository sessions,
            GuestRepository guests, CartItemRepository cart, CustomerOrderRepository orders, OrderService orderService,
            ChangeService changes, Billing billing, AssistanceService assistance, ReturnService returns,
            FeedbackService feedback, LiveUpdates live, ai.swaadh.restaurant.RestaurantService restaurants) {
        this.restaurants = restaurants;
        this.settings = settings;
        this.tables = tables;
        this.sessions = sessions;
        this.guests = guests;
        this.cart = cart;
        this.orders = orders;
        this.orderService = orderService;
        this.changes = changes;
        this.billing = billing;
        this.assistance = assistance;
        this.returns = returns;
        this.feedback = feedback;
        this.live = live;
    }

    DiningTable table(String qrToken) {
        return tables.findByQrToken(qrToken)
                .orElseThrow(() -> Problem.notFound("This QR code isn't valid. Please ask a member of staff."));
    }

    /** Empty when this phone hasn't joined the visit that is open now at this table. */
    Optional<Visit> find(String qrToken, String cookie) {
        DiningTable table = table(qrToken);
        if (cookie == null) {
            return Optional.empty();
        }
        return sessions.findByOpenTableId(table.id).flatMap(session -> guests.findByTokenHash(Tokens.hash(cookie))
                .filter(guest -> guest.sessionId == session.id)
                .map(guest -> new Visit(table.id, session.id, guest.id)));
    }

    /** A phone that was at this table in a visit staff have since closed. */
    Optional<Past> past(String qrToken, String cookie) {
        DiningTable table = table(qrToken);
        if (cookie == null) {
            return Optional.empty();
        }
        return guests.findByTokenHash(Tokens.hash(cookie)).flatMap(guest -> sessions.findById(guest.sessionId)
                .filter(session -> session.tableId == table.id && session.closedAt != null)
                .map(session -> new Past(session.id, guest.id)));
    }

    Visit require(String qrToken, String cookie) {
        return find(qrToken, cookie).orElseThrow(
                () -> Problem.forbidden("You haven't joined this table. Please scan the QR code again."));
    }

    /** Returns the secret for the phone's cookie. Works only while staff have the table open. */
    @Transactional
    String join(String qrToken) {
        DiningTable table = table(qrToken);
        long sessionId = sessions.findOpenId(table.id).orElseThrow(VisitService::notOpen);
        TableSession session = sessions.lock(sessionId).orElseThrow(VisitService::notOpen);
        if (session.closedAt != null) {
            throw notOpen();
        }
        int phones = guests.countBySessionId(session.id);
        if (phones >= MAX_PHONES) {
            throw Problem.conflict("table_full", "Too many phones have joined this table. Please ask a member of staff.");
        }
        String token = Tokens.random();
        Guest guest = new Guest();
        guest.sessionId = session.id;
        guest.number = phones + 1;
        guest.tokenHash = Tokens.hash(token);
        guest.joinedAt = Instant.now();
        guests.save(guest);
        live.changed(LiveUpdates.STAFF);
        return token;
    }

    @Transactional(readOnly = true)
    State state(String qrToken, String cookie) {
        DiningTable table = table(qrToken);
        boolean open = sessions.findByOpenTableId(table.id).isPresent();
        Optional<Visit> found = find(qrToken, cookie);
        if (found.isEmpty()) {
            PastVisit pastVisit = past(qrToken, cookie).map(this::pastVisit).orElse(null);
            return new State(restaurants.current().name, table.number, open, null, null, List.of(), null, null, null, List.of(),
                    List.of(), null, pastVisit, Instant.now());
        }
        Visit visit = found.get();
        TableSession session = sessions.findById(visit.sessionId()).orElseThrow();
        Map<Long, Integer> guestNumbers = guests.findBySessionId(session.id).stream()
                .collect(Collectors.toMap(guest -> guest.id, guest -> guest.number));

        List<CartItem> lines = cart.findBySessionIdOrderById(session.id);
        Map<Long, Dish> dishes = orderService.dishesFor(lines);
        List<CartLine> cartLines = lines.stream().map(line -> {
            Dish dish = dishes.get(line.dishId);
            return new CartLine(line.id, dish.id, dish.name, dish.pricePaise, line.quantity, line.preferences, line.note,
                    guestNumbers.get(line.guestId), dish.available);
        }).toList();

        List<CustomerOrder> placed = orders.findBySessionIdOrderById(session.id);
        List<OrderItem> items = orderService.itemsOf(placed);
        Map<Long, ChangeRequest> requests = changes.latestFor(items);
        Map<Long, ReturnRequest> afterService = returns.latestFor(items);
        Billing.Account account = billing.account(session.id);
        List<Order> orderViews = placed.stream().map(order -> new Order(order.id, order.status, order.placedAt, order.dueAt,
                order.reason,
                items.stream().filter(item -> item.orderId == order.id)
                        .map(item -> new OrderLine(item.id, item.dishId, item.dishName, item.unitPricePaise,
                                item.quantity, item.preferences, item.note, item.status,
                                requests.containsKey(item.id) ? requests.get(item.id).status : null,
                                after(afterService.get(item.id)))).toList())).toList();

        return new State(restaurants.current().name, table.number, true, guestNumbers.get(visit.guestId()),
                new Cart(session.cartVersion, cartLines, orderService.cartBill(lines, dishes)), orderViews,
                account.bill(), account.paidPaise(), account.duePaise(), assistance.forGuest(session.id),
                feedback.forGuest(session.id), feedback.rating(session, visit.guestId()), null, Instant.now());
    }

    private PastVisit pastVisit(Past past) {
        TableSession session = sessions.findById(past.sessionId()).orElseThrow();
        if (session.closedAt.isBefore(Instant.now().minus(FeedbackService.RATE_AFTER_CLOSE))) {
            return null;
        }
        List<OrderItem> items = orderService.itemsOf(orders.findBySessionIdOrderById(session.id)).stream()
                .filter(item -> item.status == OrderItemStatus.ACTIVE).toList();
        Billing.Account account = billing.account(session.id);
        return new PastVisit(items.stream().map(item -> new ReceiptLine(item.dishName, item.quantity,
                item.unitPricePaise * item.quantity)).toList(), account.bill(), account.paidPaise(),
                feedback.rating(session, past.guestId()));
    }

    private static AfterService after(ReturnRequest request) {
        return request == null ? null : new AfterService(request.kind, request.status, request.quantity, request.reply);
    }

    private static Problem notOpen() {
        return Problem.conflict("table_closed", "This table isn't open yet. Please ask a member of staff.");
    }
}
