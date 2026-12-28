package ai.swaadh.customer;

import java.time.Duration;
import java.util.List;

import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import ai.swaadh.assistance.AssistanceService;
import ai.swaadh.common.Cookies;
import ai.swaadh.common.LiveUpdates;
import ai.swaadh.model.Preference;
import ai.swaadh.model.ServiceRequest;
import ai.swaadh.model.ReturnRequest;
import ai.swaadh.feedback.FeedbackService;
import ai.swaadh.ordering.ReturnService;
import ai.swaadh.ordering.Visit;
import ai.swaadh.common.Problem;
import java.util.Optional;
import ai.swaadh.ordering.CartService;
import ai.swaadh.ordering.ChangeService;
import ai.swaadh.ordering.MenuService;
import ai.swaadh.ordering.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Everything a guest's phone can do. {table} is the secret code from the QR sticker. */
@RestController
@RequestMapping("/api/tables/{table}")
class CustomerController {
    static final String COOKIE = "swaadh_guest";

    record NewLine(long dishId, int quantity, List<Preference> preferences, String note) {}
    record Quantity(int quantity) {}
    record PlaceOrder(long cartVersion, long totalPaise) {}
    record Placed(long orderId) {}
    record Change(int quantity, List<Preference> preferences, String note) {}
    record Changed(ChangeService.Outcome outcome) {}
    record Ask(ServiceRequest.Kind kind) {}
    record ReturnForm(ReturnRequest.Kind kind, int quantity, Long exchangeDishId, String reason) {}
    record ComplaintForm(String text) {}
    record RatingForm(int stars, String comment) {}

    private final VisitService visits;
    private final MenuService menu;
    private final CartService cart;
    private final OrderService orders;
    private final ChangeService changes;
    private final AssistanceService assistance;
    private final ReturnService returns;
    private final FeedbackService feedback;
    private final LiveUpdates live;

    CustomerController(VisitService visits, MenuService menu, CartService cart, OrderService orders,
            ChangeService changes, AssistanceService assistance, ReturnService returns, FeedbackService feedback,
            LiveUpdates live) {
        this.visits = visits;
        this.menu = menu;
        this.cart = cart;
        this.orders = orders;
        this.changes = changes;
        this.assistance = assistance;
        this.returns = returns;
        this.feedback = feedback;
        this.live = live;
    }

    @GetMapping
    VisitService.State state(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie) {
        return visits.state(table, cookie);
    }

    @GetMapping("/menu")
    List<MenuService.CategoryView> menu(@PathVariable String table) {
        visits.table(table);
        return menu.menu();
    }

    @GetMapping("/events")
    SseEmitter events(@PathVariable String table) {
        return live.subscribe(LiveUpdates.table(visits.table(table).id), LiveUpdates.MENU);
    }

    @PostMapping("/join")
    void join(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        if (visits.find(table, cookie).isEmpty()) {
            Cookies.write(request, response, COOKIE, visits.join(table), "/api/tables/" + table, Duration.ofHours(12));
        }
    }

    @PostMapping("/cart")
    void add(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @RequestBody NewLine line) {
        cart.add(visits.require(table, cookie), line.dishId(), line.quantity(), line.preferences(), line.note());
    }

    @PatchMapping("/cart/{line}")
    void setQuantity(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @PathVariable long line, @RequestBody Quantity change) {
        cart.setQuantity(visits.require(table, cookie), line, change.quantity());
    }

    @DeleteMapping("/cart/{line}")
    void remove(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @PathVariable long line) {
        cart.remove(visits.require(table, cookie), line);
    }

    @PostMapping("/orders")
    Placed place(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @RequestBody PlaceOrder form) {
        return new Placed(orders.place(visits.require(table, cookie), form.cartVersion(), form.totalPaise()));
    }

    @PostMapping("/items/{item}/change")
    Changed change(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @PathVariable long item, @RequestBody Change form) {
        return new Changed(changes.change(visits.require(table, cookie), item, form.quantity(), form.preferences(), form.note()));
    }

    @PostMapping("/items/{item}/cancel")
    Changed cancel(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @PathVariable long item) {
        return new Changed(changes.cancel(visits.require(table, cookie), item));
    }

    /** After serving: return, remake or exchange. Staff decide. */
    @PostMapping("/items/{item}/return")
    void askReturn(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @PathVariable long item, @RequestBody ReturnForm form) {
        returns.ask(visits.require(table, cookie), item, form.kind(), form.quantity(), form.exchangeDishId(), form.reason());
    }

    @PostMapping("/complaints")
    void complain(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @RequestBody ComplaintForm form) {
        feedback.complain(visits.require(table, cookie), form.text());
    }

    /** Works during the visit and, for a few hours, after staff close the table. */
    @PostMapping("/rating")
    void rate(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @RequestBody RatingForm form) {
        Optional<Visit> visit = visits.find(table, cookie);
        if (visit.isPresent()) {
            feedback.rate(visit.get().sessionId(), visit.get().guestId(), form.stars(), form.comment());
            return;
        }
        VisitService.Past past = visits.past(table, cookie)
                .orElseThrow(() -> Problem.forbidden("You haven't joined this table. Please scan the QR code again."));
        feedback.rate(past.sessionId(), past.guestId(), form.stars(), form.comment());
    }

    @PostMapping("/requests")
    void ask(@PathVariable String table, @CookieValue(name = COOKIE, required = false) String cookie,
            @RequestBody Ask form) {
        assistance.ask(visits.require(table, cookie), form.kind());
    }
}
