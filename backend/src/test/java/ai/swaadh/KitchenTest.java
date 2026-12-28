package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class KitchenTest extends AppTest {
    GuestPhone guest;
    Client kitchen;
    long order;

    @BeforeEach
    void anOrderArrives() {
        openTable(1);
        guest = new GuestPhone(1).join();
        guest.add("Garlic Naan", 2);
        guest.add("Butter Chicken", 1);
        order = guest.place().body().get("orderId").asLong();
        kitchen = signedIn("kitchen", "1111");
    }

    Reply act(String action, String body) {
        return kitchen.post("/api/kitchen/orders/" + order + "/" + action, body);
    }

    Reply start(int minutes) {
        return act("start", "{\"minutes\": " + minutes + "}");
    }

    Reply time(int minutes) {
        return act("time", "{\"minutes\": " + minutes + "}");
    }

    JsonNode ticket() {
        return kitchen.get("/api/kitchen/board").body().get("tickets").get(0);
    }

    JsonNode guestOrder() {
        return guest.state().get("orders").get(0);
    }

    long item(int index) {
        return guestOrder().get("items").get(index).get("id").asLong();
    }

    long minutesLeft() {
        return Math.round(Duration.between(Instant.now(), Instant.parse(guestOrder().get("dueAt").asString())).toSeconds() / 60.0);
    }

    Reply cancel(int index) {
        return guest.post(guest.base + "/items/" + item(index) + "/cancel", null);
    }

    Reply change(int index, int quantity, String preferences, String note) {
        return guest.post(guest.base + "/items/" + item(index) + "/change",
                "{\"quantity\": %d, \"preferences\": [%s], \"note\": \"%s\"}".formatted(quantity, preferences, note));
    }

    Reply answer(boolean accept) {
        JsonNode items = ticket().get("items");
        for (JsonNode item : items) {
            if (!item.get("request").isNull()) {
                return kitchen.post("/api/kitchen/requests/" + item.get("request").get("id").asLong(),
                        "{\"accept\": " + accept + "}");
            }
        }
        throw new AssertionError("No request is waiting");
    }

    @Test
    void theGuestSeesTheTimeTheCookSetsAndEveryAdjustment() {
        assertThat(guestOrder().get("dueAt").isNull()).isTrue();
        assertThat(ticket().get("suggestedMinutes").asInt()).isEqualTo(20);
        assertThat(start(15).status()).isEqualTo(200);
        assertThat(guestOrder().get("status").asString()).isEqualTo("COOKING");
        assertThat(minutesLeft()).isEqualTo(15);
        time(10);
        assertThat(minutesLeft()).isEqualTo(25);
        time(-5);
        assertThat(minutesLeft()).isEqualTo(20);
        time(-60);
        assertThat(minutesLeft()).isEqualTo(1);
    }

    @Test
    void addingTimeToALateOrderCountsFromNow() {
        start(10);
        db.update("update customer_order set due_at = ?", java.sql.Timestamp.from(Instant.now().minusSeconds(900)));
        assertThat(time(-5).code()).isEqualTo("late");
        time(5);
        assertThat(minutesLeft()).isEqualTo(5);
    }

    @Test
    void ordersOnlyMoveForwardInTheRightOrder() {
        assertThat(act("ready", null).status()).isEqualTo(409);
        assertThat(time(5).status()).isEqualTo(409);
        assertThat(start(0).status()).isEqualTo(400);
        assertThat(start(500).status()).isEqualTo(400);
        start(10);
        assertThat(start(10).status()).isEqualTo(409);
        assertThat(act("ready", null).status()).isEqualTo(200);
        assertThat(guestOrder().get("status").asString()).isEqualTo("READY");
        assertThat(act("back-to-cooking", null).status()).isEqualTo(200);
        assertThat(guestOrder().get("status").asString()).isEqualTo("COOKING");
    }

    @Test
    void beforeCookingChangesHappenAtOnce() {
        assertThat(change(1, 1, "\"LESS_SPICY\"", "no cream").body().get("outcome").asString()).isEqualTo("DONE");
        assertThat(ticket().get("items").get(1).get("note").asString()).isEqualTo("no cream");
        assertThat(change(0, 1, "", "").body().get("outcome").asString()).isEqualTo("DONE");
        assertThat(guest.state().get("bill").get("subtotalPaise").asLong()).isEqualTo(50_000);
        assertThat(cancel(1).body().get("outcome").asString()).isEqualTo("DONE");
        assertThat(guest.state().get("bill").get("totalPaise").asLong()).isEqualTo(8_400);
        assertThat(cancel(1).code()).isEqualTo("cancelled");
        cancel(0);
        assertThat(guestOrder().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(kitchen.get("/api/kitchen/board").body().get("tickets").size()).isZero();
        assertThat(guest.state().get("bill").get("totalPaise").asLong()).isZero();
        assertThat(start(10).status()).isEqualTo(409);
    }

    @Test
    void onceCookingADishCanOnlyBeAddedTo() {
        start(15);
        assertThat(cancel(1).code()).isEqualTo("cooking_started");
        assertThat(change(0, 1, "", "").code()).isEqualTo("cooking_started");
        assertThat(guest.state().get("bill").get("subtotalPaise").asLong()).isEqualTo(58_000);
        assertThat(ticket().get("items").get(1).get("request").isNull()).isTrue();

        assertThat(change(0, 2, "\"LESS_OIL\"", "extra chutney").body().get("outcome").asString()).isEqualTo("ASKED_KITCHEN");
        assertThat(change(0, 2, "\"LESS_OIL\"", "extra chutney").code()).isEqualTo("already_asked");
        assertThat(answer(false).status()).isEqualTo(200);
        assertThat(guestOrder().get("items").get(0).get("request").asString()).isEqualTo("DECLINED");

        change(0, 2, "\"LESS_OIL\"", "extra chutney");
        answer(true);
        JsonNode dish = ticket().get("items").get(0);
        assertThat(dish.get("quantity").asInt()).isEqualTo(2);
        assertThat(dish.get("preferences").get(0).asString()).isEqualTo("LESS_OIL");
        assertThat(dish.get("note").asString()).isEqualTo("extra chutney");
        assertThat(guest.state().get("bill").get("subtotalPaise").asLong()).isEqualTo(58_000);

        // Nothing already asked for can be taken away.
        assertThat(change(0, 2, "", "extra chutney").code()).isEqualTo("cooking_started");
        assertThat(change(0, 2, "\"LESS_OIL\"", "").code()).isEqualTo("cooking_started");
        assertThat(change(0, 2, "\"LESS_OIL\"", "extra chutney, on the side").body().get("outcome").asString())
                .isEqualTo("ASKED_KITCHEN");
    }

    @Test
    void aRequestIsAnsweredOnlyOnce() {
        start(15);
        change(0, 2, "\"LESS_OIL\"", "extra chutney");
        long request = ticket().get("items").get(0).get("request").get("id").asLong();
        answer(false);
        assertThat(kitchen.post("/api/kitchen/requests/" + request, "{\"accept\": true}").code()).isEqualTo("already_decided");
        assertThat(guest.state().get("bill").get("subtotalPaise").asLong()).isEqualTo(58_000);
    }

    @Test
    void badChangesAreRefused() {
        assertThat(change(0, 3, "", "").status()).isEqualTo(400);
        assertThat(change(0, 0, "", "").status()).isEqualTo(400);
        assertThat(change(0, 2, "", "").status()).isEqualTo(400);
        assertThat(change(0, 1, "\"NO_ICE\"", "").status()).isEqualTo(400);
        db.update("update customer_order set status = 'SERVED'");
        assertThat(cancel(0).code()).isEqualTo("too_late");
    }

    @Test
    void aGuestCannotChangeAnotherTablesDish() {
        openTable(2);
        GuestPhone other = new GuestPhone(2).join();
        assertThat(other.post(other.base + "/items/" + item(0) + "/cancel", null).status()).isEqualTo(404);
        assertThat(other.post(guest.base + "/items/" + item(0) + "/cancel", null).status()).isEqualTo(403);
    }

    /** Whoever comes first, the result must be consistent: cancelled at once, or refused because cooking began. */
    @Test
    void cancellingWhileTheCookTapsStartNeverGetsLost() {
        for (int round = 0; round < 10; round++) {
            guest.add("Tandoori Roti", 1);
            order = guest.place().body().get("orderId").asLong();
            long item = db.queryForObject("select id from order_item where order_id = ?", Long.class, order);
            CompletableFuture<Reply> starting = CompletableFuture.supplyAsync(() -> start(5));
            Reply cancelled = guest.post(guest.base + "/items/" + item + "/cancel", null);
            Reply started = starting.join();
            boolean instantly = cancelled.status() == 200;
            assertThat(instantly || "cooking_started".equals(cancelled.code())).isTrue();
            assertThat(started.status()).isEqualTo(instantly ? 409 : 200);
            assertThat(db.queryForObject("select status from customer_order where id = ?", String.class, order))
                    .isEqualTo(instantly ? "CANCELLED" : "COOKING");
        }
    }

    @Test
    void theKitchenMarksDishesSoldOut() {
        String path = "/api/kitchen/dishes/" + dish("Garlic Naan") + "/availability";
        assertThat(guest.post(path, "{\"available\": false}").status()).isEqualTo(401);
        assertThat(kitchen.post(path, "{\"available\": false}").status()).isEqualTo(200);
        assertThat(guest.add("Garlic Naan", 1).code()).isEqualTo("sold_out");
        kitchen.post(path, "{\"available\": true}");
        assertThat(guest.add("Garlic Naan", 1).status()).isEqualTo(200);
    }
}
