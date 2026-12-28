package ai.swaadh.kitchen;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.ordering.ChangeService;
import ai.swaadh.ordering.MenuService;

@RestController
@RequestMapping("/api/kitchen")
class KitchenController {
    record Minutes(int minutes) {}
    record Answer(boolean accept) {}
    record Availability(boolean available) {}

    private final KitchenService kitchen;
    private final ChangeService changes;
    private final MenuService menu;
    private final LiveUpdates live;

    private final ai.swaadh.common.Ownership own;

    KitchenController(KitchenService kitchen, ChangeService changes, MenuService menu, LiveUpdates live,
            ai.swaadh.common.Ownership own) {
        this.own = own;
        this.kitchen = kitchen;
        this.changes = changes;
        this.menu = menu;
        this.live = live;
    }

    @GetMapping("/board")
    KitchenService.Board board() {
        return kitchen.board();
    }

    @PostMapping("/orders/{id}/start")
    void start(@PathVariable long id, @RequestBody Minutes form) {
        own.order(id);
        kitchen.start(id, form.minutes());
    }

    @PostMapping("/orders/{id}/time")
    void adjust(@PathVariable long id, @RequestBody Minutes form) {
        own.order(id);
        kitchen.adjust(id, form.minutes());
    }

    @PostMapping("/orders/{id}/ready")
    void ready(@PathVariable long id) {
        own.order(id);
        kitchen.ready(id);
    }

    @PostMapping("/orders/{id}/back-to-cooking")
    void backToCooking(@PathVariable long id) {
        own.order(id);
        kitchen.backToCooking(id);
    }

    @PostMapping("/requests/{id}")
    void decide(@PathVariable long id, @RequestBody Answer form) {
        own.changeRequest(id);
        changes.decide(id, form.accept());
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

    @GetMapping("/events")
    SseEmitter events() {
        return live.subscribe(LiveUpdates.KITCHEN);
    }
}
