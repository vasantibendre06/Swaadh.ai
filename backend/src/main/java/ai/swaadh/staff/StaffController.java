package ai.swaadh.staff;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import ai.swaadh.assistance.AssistanceService;
import ai.swaadh.feedback.FeedbackService;
import ai.swaadh.owner.OwnerService;
import ai.swaadh.ordering.ReturnService;
import ai.swaadh.common.LiveUpdates;
import ai.swaadh.config.AppSettings;
import ai.swaadh.model.Payment;
import ai.swaadh.model.Role;
import ai.swaadh.model.ServiceRequest;
import ai.swaadh.ordering.MenuService;
import ai.swaadh.common.Ownership;
import ai.swaadh.restaurant.RestaurantService;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Everything under /api/staff needs a staff or owner sign-in, and /api/staff/owner the owner's. Every id is checked
 * against the signed-in restaurant before anything else happens.
 */
@RestController
@RequestMapping("/api/staff")
class StaffController {
    record PaymentForm(Payment.Kind kind, Payment.Method method, long amountPaise) {}
    record Serve(boolean idChecked) {}
    record Answer(ServiceRequest.Status status, String reply) {}
    record Availability(boolean available) {}
    record Created(long id) {}
    record ReturnDecision(boolean approve, String reply) {}
    record ComplaintAnswer(String reply, boolean resolve) {}
    record QrSheet(String restaurant, List<TableService.TableView> tables) {}

    private final TableService tables;
    private final FloorService floor;
    private final AssistanceService assistance;
    private final ReturnService returns;
    private final FeedbackService feedback;
    private final OwnerService owner;
    private final MenuService menu;
    private final MenuAdmin menuAdmin;
    private final Ownership own;
    private final RestaurantService restaurants;
    private final ai.swaadh.restaurant.MenuCards menuCards;
    private final PublicAddress address;
    private final AppSettings settings;
    private final LiveUpdates live;

    StaffController(TableService tables, FloorService floor, AssistanceService assistance, ReturnService returns,
            FeedbackService feedback, OwnerService owner, MenuService menu,
            MenuAdmin menuAdmin, Ownership own, RestaurantService restaurants, ai.swaadh.restaurant.MenuCards menuCards, PublicAddress address, AppSettings settings, LiveUpdates live) {
        this.tables = tables;
        this.floor = floor;
        this.assistance = assistance;
        this.returns = returns;
        this.feedback = feedback;
        this.owner = owner;
        this.menu = menu;
        this.menuAdmin = menuAdmin;
        this.own = own;
        this.restaurants = restaurants;
        this.menuCards = menuCards;
        this.address = address;
        this.settings = settings;
        this.live = live;
    }

    @GetMapping("/tables")
    List<TableService.TableView> tables(HttpServletRequest request) {
        return tables.all(address.base(request));
    }

    @GetMapping("/qr-codes")
    QrSheet qrCodes(HttpServletRequest request) {
        return new QrSheet(restaurants.current().name, tables.all(address.base(request)));
    }

    @GetMapping("/tables/{id}")
    TableService.Detail table(@PathVariable long id) {
        own.table(id);
        return tables.detail(id);
    }

    @PostMapping("/tables/{id}/open")
    void open(@PathVariable long id) {
        own.table(id);
        tables.open(id);
    }

    @PostMapping("/tables/{id}/close")
    void close(@PathVariable long id) {
        own.table(id);
        tables.close(id);
    }

    @PostMapping("/tables/{id}/payments")
    void pay(@PathVariable long id, @RequestBody PaymentForm form, HttpServletRequest request) {
        own.table(id);
        floor.record(id, form.kind(), form.method(), form.amountPaise(), role(request));
    }

    @GetMapping("/ready")
    List<FloorService.ToServe> ready() {
        return floor.readyToServe();
    }

    @PostMapping("/orders/{id}/served")
    void served(@PathVariable long id, @RequestBody Serve form) {
        own.order(id);
        floor.serve(id, form.idChecked());
    }

    @GetMapping("/requests")
    List<AssistanceService.StaffView> requests() {
        return assistance.open();
    }

    @PostMapping("/requests/{id}")
    void answer(@PathVariable long id, @RequestBody Answer form) {
        own.serviceRequest(id);
        assistance.answer(id, form.status(), form.reply());
    }

    @GetMapping("/returns")
    List<ReturnService.StaffView> returns() {
        return returns.open();
    }

    /** Approving a return or exchange takes the dish off the bill; a remake or exchange goes to the kitchen. */
    @PostMapping("/returns/{id}")
    void decide(@PathVariable long id, @RequestBody ReturnDecision form, HttpServletRequest request) {
        own.returnRequest(id);
        returns.decide(id, form.approve(), form.reply(), role(request));
    }

    @GetMapping("/complaints")
    List<FeedbackService.StaffComplaint> complaints() {
        return feedback.open();
    }

    @PostMapping("/complaints/{id}")
    void answerComplaint(@PathVariable long id, @RequestBody ComplaintAnswer form) {
        own.complaint(id);
        feedback.answer(id, form.reply(), form.resolve());
    }

    @GetMapping("/menu")
    List<MenuService.CategoryView> menu() {
        return menu.menu();
    }

    @PostMapping("/dishes/{id}/availability")
    void availability(@PathVariable long id, @RequestBody Availability form) {
        own.dish(id);
        menu.setAvailable(id, form.available());
    }

    /** Owner only, like everything under /owner. */
    @GetMapping("/owner/sales")
    OwnerService.Report sales(@org.springframework.web.bind.annotation.RequestParam(defaultValue = "7") int days) {
        return owner.report(days);
    }

    @PostMapping("/owner/dishes")
    Created create(@RequestBody MenuAdmin.DishForm form) {
        return new Created(menuAdmin.create(form));
    }

    @PutMapping("/owner/dishes/{id}")
    void update(@PathVariable long id, @RequestBody MenuAdmin.DishForm form) {
        own.dish(id);
        menuAdmin.update(id, form);
    }

    @GetMapping("/events")
    SseEmitter events() {
        return live.subscribe(LiveUpdates.STAFF);
    }

    record Pins(String staffPin, String kitchenPin) {}
    record AddTables(int count) {}
    record Section(String name) {}

    @GetMapping("/owner/restaurant")
    RestaurantService.Settings settings() {
        return restaurants.settings();
    }

    @PutMapping("/owner/restaurant")
    void updateRestaurant(@RequestBody RestaurantService.Profile profile) {
        restaurants.updateProfile(profile);
    }

    /** Devices signed in with an old PIN are signed out. */
    @PutMapping("/owner/pins")
    void pins(@RequestBody Pins form) {
        restaurants.changePins(form.staffPin(), form.kitchenPin());
    }

    @PostMapping("/owner/tables")
    void addTables(@RequestBody AddTables form) {
        restaurants.addTables(ai.swaadh.common.Tenant.id(), form.count());
    }

    @PostMapping("/owner/categories")
    Created addSection(@RequestBody Section form) {
        return new Created(restaurants.addCategory(form.name()));
    }

    record ImportForm(List<ai.swaadh.restaurant.MenuCards.ImportItem> items) {}

    /** The body is one photo of a printed menu. Answers with a draft; nothing is saved. Can take a few minutes. */
    @PostMapping(path = "/owner/menu/read", consumes = {"image/jpeg", "image/png", "image/webp"})
    ai.swaadh.restaurant.MenuCards.Draft readMenu(@RequestBody byte[] photo) {
        return menuCards.read(photo);
    }

    @PostMapping("/owner/menu/import")
    ai.swaadh.restaurant.MenuCards.Imported importMenu(@RequestBody ImportForm form) {
        return menuCards.add(form.items());
    }

    private static Role role(HttpServletRequest request) {
        return (Role) request.getAttribute(Role.class.getName());
    }
}
