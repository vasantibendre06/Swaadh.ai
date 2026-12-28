package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** Serving, paying and closing a table, and guests asking staff for things. */
class FloorTest extends AppTest {
    GuestPhone guest;
    Client kitchen;
    Client staff;

    @BeforeEach
    void setUp() {
        openTable(1);
        guest = new GuestPhone(1).join();
        kitchen = signedIn("kitchen", "1111");
        staff = signedIn("staff", "2222");
    }

    long orderReady(String... dishes) {
        for (String dish : dishes) {
            guest.add(dish, 1);
        }
        long order = guest.place().body().get("orderId").asLong();
        kitchen.post("/api/kitchen/orders/" + order + "/start", "{\"minutes\": 5}");
        kitchen.post("/api/kitchen/orders/" + order + "/ready", null);
        return order;
    }

    Reply serve(long order, boolean idChecked) {
        return staff.post("/api/staff/orders/" + order + "/served", "{\"idChecked\": " + idChecked + "}");
    }

    Reply pay(String kind, String method, long paise) {
        return staff.post("/api/staff/tables/" + tableId(1) + "/payments",
                "{\"kind\": \"%s\", \"method\": \"%s\", \"amountPaise\": %d}".formatted(kind, method, paise));
    }

    Reply close() {
        return staff.post("/api/staff/tables/" + tableId(1) + "/close", null);
    }

    JsonNode detail() {
        return staff.get("/api/staff/tables/" + tableId(1)).body();
    }

    @Test
    void aFullVisitFromOrderToClosedTable() {
        long order = orderReady("Butter Chicken", "Garlic Naan");
        assertThat(staff.get("/api/staff/ready").body().get(0).get("alcohol").asBoolean()).isFalse();
        assertThat(close().code()).isEqualTo("in_progress");
        assertThat(serve(order, false).status()).isEqualTo(200);
        assertThat(guest.state().get("orders").get(0).get("status").asString()).isEqualTo("SERVED");
        assertThat(staff.get("/api/staff/ready").body().size()).isZero();

        assertThat(close().code()).isEqualTo("unpaid");
        assertThat(pay("PAYMENT", "CASH", 20_000).status()).isEqualTo(200);
        assertThat(guest.state().get("duePaise").asLong()).isEqualTo(32_500);
        assertThat(pay("PAYMENT", "UPI", 32_501).status()).isEqualTo(400);
        assertThat(pay("PAYMENT", "UPI", 32_500).status()).isEqualTo(200);
        assertThat(pay("PAYMENT", "CARD", 100).code()).isEqualTo("nothing_due");
        JsonNode paid = detail();
        assertThat(paid.get("paidPaise").asLong()).isEqualTo(52_500);
        assertThat(paid.get("payments").size()).isEqualTo(2);

        assertThat(close().status()).isEqualTo(200);
        assertThat(guest.state().get("guest").isNull()).isTrue();
    }

    @Test
    void alcoholNeedsAnIdCheck() {
        long order = orderReady("Lager Beer (330 ml)", "Garlic Naan");
        assertThat(staff.get("/api/staff/ready").body().get(0).get("alcohol").asBoolean()).isTrue();
        assertThat(serve(order, false).code()).isEqualTo("id_check");
        assertThat(serve(order, true).status()).isEqualTo(200);
        assertThat(db.queryForObject("select id_checked from customer_order", Boolean.class)).isTrue();
        assertThat(serve(order, true).code()).isEqualTo("wrong_status");
    }

    @Test
    void servingEndsAnyRequestStillWaiting() {
        long order = orderReady("Butter Chicken");
        long item = guest.state().get("orders").get(0).get("items").get(0).get("id").asLong();
        guest.post(guest.base + "/items/" + item + "/change", "{\"quantity\": 1, \"preferences\": [], \"note\": \"extra gravy\"}");
        assertThat(guest.state().get("orders").get(0).get("items").get(0).get("request").asString()).isEqualTo("PENDING");
        serve(order, false);
        assertThat(guest.state().get("orders").get(0).get("items").get(0).get("request").asString()).isEqualTo("EXPIRED");
        assertThat(guest.post(guest.base + "/items/" + item + "/cancel", null).code()).isEqualTo("too_late");
    }

    @Test
    void doubleTappingRecordPaymentChargesOnce() throws Exception {
        serve(orderReady("Garlic Naan"), false);
        List<CompletableFuture<Reply>> taps = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            taps.add(CompletableFuture.supplyAsync(() -> pay("PAYMENT", "CASH", 8_400)));
        }
        long ok = taps.stream().map(CompletableFuture::join).filter(r -> r.status() == 200).count();
        assertThat(ok).isEqualTo(1);
        assertThat(detail().get("paidPaise").asLong()).isEqualTo(8_400);
    }

    @Test
    void anOverpaidTableMustBeRefundedBeforeClosing() {
        long order = guestOrders("Butter Chicken", "Garlic Naan");
        pay("PAYMENT", "CARD", 52_500);
        long item = guest.state().get("orders").get(0).get("items").get(1).get("id").asLong();
        guest.post(guest.base + "/items/" + item + "/cancel", null);
        kitchen.post("/api/kitchen/orders/" + order + "/start", "{\"minutes\": 5}");
        kitchen.post("/api/kitchen/orders/" + order + "/ready", null);
        serve(order, false);

        assertThat(detail().get("duePaise").asLong()).isEqualTo(-8_400);
        assertThat(close().code()).isEqualTo("refund_due");
        assertThat(pay("PAYMENT", "CASH", 100).code()).isEqualTo("nothing_due");
        assertThat(pay("REFUND", "CASH", 8_401).status()).isEqualTo(400);
        assertThat(pay("REFUND", "CASH", 8_400).status()).isEqualTo(200);
        assertThat(close().status()).isEqualTo(200);
    }

    long guestOrders(String... dishes) {
        for (String dish : dishes) {
            guest.add(dish, 1);
        }
        return guest.place().body().get("orderId").asLong();
    }

    @Test
    void guestsAskForThingsAndStaffAnswer() {
        assertThat(guest.post(guest.base + "/requests", "{\"kind\": \"WATER\"}").status()).isEqualTo(200);
        guest.post(guest.base + "/requests", "{\"kind\": \"WATER\"}");
        guest.post(guest.base + "/requests", "{\"kind\": \"BILL\"}");
        assertThat(guest.post(guest.base + "/requests", "{\"kind\": \"FREE_FOOD\"}").status()).isEqualTo(400);

        JsonNode open = staff.get("/api/staff/requests").body();
        assertThat(open.size()).isEqualTo(2);
        assertThat(open.get(0).get("table").asInt()).isEqualTo(1);
        long water = open.get(0).get("id").asLong();

        staff.post("/api/staff/requests/" + water, "{\"status\": \"ON_THE_WAY\", \"reply\": \"Coming in a minute\"}");
        JsonNode seen = guest.state().get("requests").get(0);
        assertThat(seen.get("status").asString()).isEqualTo("ON_THE_WAY");
        assertThat(seen.get("reply").asString()).isEqualTo("Coming in a minute");

        staff.post("/api/staff/requests/" + water, "{\"status\": \"DONE\"}");
        assertThat(staff.post("/api/staff/requests/" + water, "{\"status\": \"DONE\"}").code()).isEqualTo("already_done");
        assertThat(staff.get("/api/staff/requests").body().size()).isEqualTo(1);
        assertThat(staff.post("/api/staff/requests/" + water, "{\"status\": \"OPEN\"}").status()).isEqualTo(400);

        openTable(2);
        GuestPhone other = new GuestPhone(2).join();
        assertThat(other.state().get("requests").size()).isZero();
        assertThat(new Client().post(guest.base + "/requests", "{\"kind\": \"WATER\"}").status()).isEqualTo(403);
    }

    @Test
    void onlyTheOwnerEditsDishesAndGuestsSeeChangesAtOnce() {
        long mains = db.queryForObject("select id from category where name = 'Mains'", Long.class);
        String form = """
                {"categoryId": %d, "name": "Test Kadai Paneer", "description": "Paneer with peppers.", "taste": "Spiced",
                 "price": 335.50, "vegetarian": true, "spiceLevel": 2, "ingredients": ["paneer", " capsicum ", ""],
                 "allergens": ["milk"], "preferences": ["LESS_SPICY"], "prepMinutes": 15, "alcohol": false, "available": true}"""
                .formatted(mains);
        assertThat(staff.post("/api/staff/owner/dishes", form).status()).isEqualTo(403);
        Client owner = signedIn("staff", "9999");
        long id = owner.post("/api/staff/owner/dishes", form).body().get("id").asLong();
        assertThat(owner.post("/api/staff/owner/dishes", form).code()).isEqualTo("duplicate");

        JsonNode dish = findDish(guest.get(guest.base + "/menu").body(), "Test Kadai Paneer");
        assertThat(dish.get("pricePaise").asLong()).isEqualTo(33_550);
        assertThat(dish.get("ingredients").toString()).isEqualTo("[\"paneer\",\"capsicum\"]");

        guest.add("Test Kadai Paneer", 1);
        guest.place();
        owner.send("PUT", "/api/staff/owner/dishes/" + id, form.replace("335.50", "400"));
        assertThat(guest.state().get("bill").get("subtotalPaise").asLong()).isEqualTo(33_550);
        assertThat(owner.send("PUT", "/api/staff/owner/dishes/" + id, form.replace("335.50", "-1")).status()).isEqualTo(400);
        assertThat(owner.send("PUT", "/api/staff/owner/dishes/" + id, form.replace("335.50", "1.005")).status()).isEqualTo(400);
        assertThat(owner.send("PUT", "/api/staff/owner/dishes/" + id, form.replace("\"spiceLevel\": 2", "\"spiceLevel\": 9")).status())
                .isEqualTo(400);
        assertThat(owner.send("PUT", "/api/staff/owner/dishes/" + id, form.replace("\"ingredients\": [\"paneer\", \" capsicum \", \"\"]", "\"ingredients\": []")).status())
                .isEqualTo(400);

        assertThat(staff.post("/api/staff/dishes/" + id + "/availability", "{\"available\": false}").status()).isEqualTo(200);
        assertThat(findDish(guest.get(guest.base + "/menu").body(), "Test Kadai Paneer").get("available").asBoolean()).isFalse();
    }

    static JsonNode findDish(JsonNode menu, String name) {
        for (JsonNode category : menu) {
            for (JsonNode dish : category.get("dishes")) {
                if (dish.get("name").asString().equals(name)) {
                    return dish;
                }
            }
        }
        throw new AssertionError(name + " is not on the menu");
    }
}
