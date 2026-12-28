package ai.swaadh.waiter;

import java.util.List;

import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import ai.swaadh.customer.GuestAccess;

@RestController
@RequestMapping("/api/tables/{table}/chat")
class WaiterController {
    record Chat(boolean available, String unavailableMessage, List<WaiterService.Entry> messages) {}
    record Ask(String message, String language) {}

    private final WaiterService waiter;
    private final GuestAccess access;

    WaiterController(WaiterService waiter, GuestAccess access) {
        this.waiter = waiter;
        this.access = access;
    }

    @GetMapping
    Chat chat(@PathVariable String table, @CookieValue(name = GuestAccess.COOKIE, required = false) String cookie) {
        boolean available = waiter.available();
        return new Chat(available, available ? null : WaiterService.UNAVAILABLE, waiter.history(access.require(table, cookie)));
    }

    @PostMapping
    WaiterService.Answer ask(@PathVariable String table,
            @CookieValue(name = GuestAccess.COOKIE, required = false) String cookie, @RequestBody Ask form) {
        return waiter.ask(access.require(table, cookie), form.message(), form.language());
    }
}
