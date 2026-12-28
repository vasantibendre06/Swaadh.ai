package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** Returns, remakes and exchanges after serving, complaints, and ratings. */
class ReturnsTest extends AppTest {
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

    /** Orders the dishes, cooks them and serves them. Returns the order id. */
    long served(String dish, int quantity, String... more) {
        guest.add(dish, quantity);
        for (String other : more) {
            guest.add(other, 1);
        }
        long order = guest.place().body().get("orderId").asLong();
        kitchen.post("/api/kitchen/orders/" + order + "/start", "{\"minutes\": 5}");
        kitchen.post("/api/kitchen/orders/" + order + "/ready", null);
        assertThat(staff.post("/api/staff/orders/" + order + "/served", "{\"idChecked\": false}").status()).isEqualTo(200);
        return order;
    }

    long item(String dish) {
        for (JsonNode order : guest.state().get("orders")) {
            for (JsonNode line : order.get("items")) {
                if (line.get("name").asString().equals(dish) && line.get("status").asString().equals("ACTIVE")) {
                    return line.get("id").asLong();
                }
            }
        }
        throw new AssertionError("No active " + dish);
    }

    Reply ask(GuestPhone phone, long item, String kind, int quantity, Long exchange, String reason) {
        return phone.post(phone.base + "/items/" + item + "/return",
                "{\"kind\": \"%s\", \"quantity\": %d, \"exchangeDishId\": %s, \"reason\": \"%s\"}"
                        .formatted(kind, quantity, exchange == null ? "null" : exchange.toString(), reason));
    }

    long onlyReturn() {
        JsonNode open = staff.get("/api/staff/returns").body();
        assertThat(open.size()).isEqualTo(1);
        return open.get(0).get("id").asLong();
    }

    Reply decide(long id, boolean approve, String reply) {
        return staff.post("/api/staff/returns/" + id, "{\"approve\": %s, \"reply\": \"%s\"}".formatted(approve, reply));
    }

    long total() {
        return guest.state().get("bill").get("totalPaise").asLong();
    }

    long due() {
        return guest.state().get("duePaise").asLong();
    }

    Reply pay(String kind, long paise) {
        return staff.post("/api/staff/tables/" + tableId(1) + "/payments",
                "{\"kind\": \"%s\", \"method\": \"CASH\", \"amountPaise\": %d}".formatted(kind, paise));
    }

    @Test
    void anApprovedReturnComesOffTheBillOnlyWhenStaffApprove() {
        served("Butter Chicken", 1, "Garlic Naan");
        assertThat(total()).isEqualTo(44100 + 8400);
        assertThat(ask(guest, item("Butter Chicken"), "RETURN", 1, null, "It was cold").status()).isEqualTo(200);
        assertThat(total()).as("nothing changes until staff decide").isEqualTo(52500);
        JsonNode open = staff.get("/api/staff/returns").body().get(0);
        assertThat(open.get("dish").asString()).isEqualTo("Butter Chicken");
        assertThat(open.get("reason").asString()).isEqualTo("It was cold");
        assertThat(open.get("table").asInt()).isEqualTo(1);

        assertThat(decide(open.get("id").asLong(), true, "Sorry about that").status()).isEqualTo(200);
        assertThat(total()).isEqualTo(8400);
        JsonNode line = guest.state().get("orders").get(0).get("items").get(0);
        assertThat(line.get("status").asString()).isEqualTo("RETURNED");
        assertThat(line.get("afterService").get("status").asString()).isEqualTo("APPROVED");
        assertThat(line.get("afterService").get("reply").asString()).isEqualTo("Sorry about that");
        assertThat(db.queryForObject("select value_paise from return_request", Long.class)).isEqualTo(44100);
        assertThat(staff.get("/api/staff/returns").body().size()).isZero();
    }

    @Test
    void aReturnAfterPayingIsOwedAsARefundBeforeTheTableCanClose() {
        served("Butter Chicken", 1, "Garlic Naan");
        assertThat(pay("PAYMENT", 52500).status()).isEqualTo(200);
        ask(guest, item("Butter Chicken"), "RETURN", 1, null, "Too salty");
        Reply closing = staff.post("/api/staff/tables/" + tableId(1) + "/close", null);
        assertThat(closing.code()).as("an open return blocks closing").isEqualTo("returns_open");
        decide(onlyReturn(), true, "");
        assertThat(due()).isEqualTo(-44100);
        assertThat(staff.post("/api/staff/tables/" + tableId(1) + "/close", null).code()).isEqualTo("refund_due");
        assertThat(pay("REFUND", 44100).status()).isEqualTo(200);
        assertThat(staff.post("/api/staff/tables/" + tableId(1) + "/close", null).status()).isEqualTo(200);
    }

    @Test
    void returningSomeOfADishSplitsTheLine() {
        served("Garlic Naan", 3);
        ask(guest, item("Garlic Naan"), "RETURN", 1, null, "Burnt");
        decide(onlyReturn(), true, "");
        JsonNode items = guest.state().get("orders").get(0).get("items");
        assertThat(items.size()).isEqualTo(2);
        assertThat(items.get(0).get("quantity").asInt()).isEqualTo(2);
        assertThat(items.get(0).get("status").asString()).isEqualTo("ACTIVE");
        assertThat(items.get(1).get("quantity").asInt()).isEqualTo(1);
        assertThat(items.get(1).get("status").asString()).isEqualTo("RETURNED");
        assertThat(total()).isEqualTo(16800);
    }

    @Test
    void aRemakeGoesToTheKitchenFreeAndTheBillStaysTheSame() {
        served("Butter Chicken", 1);
        ask(guest, item("Butter Chicken"), "REMAKE", 1, null, "Too spicy");
        decide(onlyReturn(), true, "Coming right up");
        assertThat(total()).isEqualTo(44100);
        JsonNode ticket = kitchen.get("/api/kitchen/board").body().get("tickets").get(0);
        assertThat(ticket.get("reason").asString()).isEqualTo("REMAKE");
        assertThat(ticket.get("items").get(0).get("name").asString()).isEqualTo("Butter Chicken");
        JsonNode remake = guest.state().get("orders").get(1);
        assertThat(remake.get("reason").asString()).isEqualTo("REMAKE");
        assertThat(remake.get("items").get(0).get("unitPricePaise").asLong()).isZero();
    }

    @Test
    void anExchangeSwapsTheDishAtTheNewDishsPrice() {
        served("Butter Chicken", 1);
        long dal = dish("Dal Makhani");
        long dalPrice = db.queryForObject("select price_paise from dish where id = ?", Long.class, dal);
        ask(guest, item("Butter Chicken"), "EXCHANGE", 1, dal, "Not what I expected");
        assertThat(staff.get("/api/staff/returns").body().get(0).get("exchangeFor").asString()).isEqualTo("Dal Makhani");
        decide(onlyReturn(), true, "");
        assertThat(total()).isEqualTo(dalPrice + Math.round(dalPrice * 0.05));
        JsonNode ticket = kitchen.get("/api/kitchen/board").body().get("tickets").get(0);
        assertThat(ticket.get("reason").asString()).isEqualTo("EXCHANGE");
        assertThat(ticket.get("items").get(0).get("name").asString()).isEqualTo("Dal Makhani");
    }

    @Test
    void aDeclinedRequestChangesNothingAndTheGuestSeesWhy() {
        served("Butter Chicken", 1);
        ask(guest, item("Butter Chicken"), "RETURN", 1, null, "Didn't like it");
        assertThat(decide(onlyReturn(), false, "It was eaten, sorry").status()).isEqualTo(200);
        assertThat(total()).isEqualTo(44100);
        JsonNode after = guest.state().get("orders").get(0).get("items").get(0).get("afterService");
        assertThat(after.get("status").asString()).isEqualTo("DECLINED");
        assertThat(after.get("reply").asString()).isEqualTo("It was eaten, sorry");
        long id = db.queryForObject("select id from return_request", Long.class);
        assertThat(decide(id, true, "").code()).isEqualTo("already_decided");
    }

    @Test
    void theRulesForAskingAreCheckedByTheServer() {
        guest.add("Butter Chicken", 1);
        guest.place();
        long notServed = item("Butter Chicken");
        assertThat(ask(guest, notServed, "RETURN", 1, null, "cold").code()).isEqualTo("not_served");

        served("Garlic Naan", 2);
        long naan = item("Garlic Naan");
        assertThat(ask(guest, naan, "RETURN", 1, null, " ").status()).isEqualTo(400);
        assertThat(ask(guest, naan, "RETURN", 3, null, "burnt").status()).as("more than ordered").isEqualTo(400);
        assertThat(ask(guest, naan, "EXCHANGE", 1, null, "burnt").status()).as("exchange needs a dish").isEqualTo(400);
        db.update("update dish set available = false where name = 'Dal Makhani'");
        assertThat(ask(guest, naan, "EXCHANGE", 1, dish("Dal Makhani"), "burnt").code()).isEqualTo("sold_out");
        assertThat(ask(guest, naan, "REMAKE", 1, null, "burnt").status()).isEqualTo(200);
        assertThat(ask(guest, naan, "RETURN", 1, null, "burnt").code()).isEqualTo("already_asked");
    }

    @Test
    void onlyThisTablesGuestsCanAskAndOnlyStaffCanDecide() {
        served("Butter Chicken", 1);
        long mine = item("Butter Chicken");
        openTable(2);
        GuestPhone stranger = new GuestPhone(2).join();
        assertThat(ask(stranger, mine, "RETURN", 1, null, "free food please").status()).isEqualTo(404);
        Reply viaWrongTable = stranger.post("/api/tables/" + qr(1) + "/items/" + mine + "/return",
                "{\"kind\": \"RETURN\", \"quantity\": 1, \"reason\": \"x\"}");
        assertThat(viaWrongTable.status()).isEqualTo(403);

        ask(guest, mine, "RETURN", 1, null, "cold");
        long id = onlyReturn();
        assertThat(guest.post("/api/staff/returns/" + id, "{\"approve\": true}").status()).isIn(401, 403);
        assertThat(kitchen.post("/api/staff/returns/" + id, "{\"approve\": true}").status()).isIn(401, 403);
        assertThat(total()).isEqualTo(44100);
    }

    @Test
    void complaintsGetAReplyAndAreResolvedByStaff() {
        assertThat(guest.post(guest.base + "/complaints", "{\"text\": \"  \"}").status()).isEqualTo(400);
        assertThat(guest.post(guest.base + "/complaints", "{\"text\": \"We waited 40 minutes for water\"}").status())
                .isEqualTo(200);
        JsonNode open = staff.get("/api/staff/complaints").body();
        assertThat(open.size()).isEqualTo(1);
        assertThat(open.get(0).get("text").asString()).isEqualTo("We waited 40 minutes for water");
        long id = open.get(0).get("id").asLong();

        staff.post("/api/staff/complaints/" + id, "{\"reply\": \"So sorry, coming now\", \"resolve\": false}");
        JsonNode mine = guest.state().get("complaints").get(0);
        assertThat(mine.get("reply").asString()).isEqualTo("So sorry, coming now");
        assertThat(mine.get("status").asString()).isEqualTo("OPEN");

        staff.post("/api/staff/complaints/" + id, "{\"reply\": \"\", \"resolve\": true}");
        assertThat(guest.state().get("complaints").get(0).get("status").asString()).isEqualTo("RESOLVED");
        assertThat(staff.get("/api/staff/complaints").body().size()).isZero();
        assertThat(staff.post("/api/staff/complaints/" + id, "{\"resolve\": true}").code()).isEqualTo("already_resolved");
    }

    @Test
    void ratingsAreOnlyAllowedOnceAfterPaying() {
        Reply early = guest.post(guest.base + "/rating", "{\"stars\": 5, \"comment\": \"\"}");
        assertThat(early.code()).isEqualTo("not_paid");
        served("Butter Chicken", 1);
        assertThat(guest.state().get("rating").get("allowed").asBoolean()).isFalse();
        assertThat(guest.post(guest.base + "/rating", "{\"stars\": 5}").code()).isEqualTo("not_paid");

        pay("PAYMENT", 44100);
        assertThat(guest.state().get("rating").get("allowed").asBoolean()).isTrue();
        assertThat(guest.post(guest.base + "/rating", "{\"stars\": 6}").status()).isEqualTo(400);
        assertThat(guest.post(guest.base + "/rating", "{\"stars\": 4, \"comment\": \"Lovely naan\"}").status())
                .isEqualTo(200);
        assertThat(guest.state().get("rating").get("stars").asInt()).isEqualTo(4);
        assertThat(guest.state().get("rating").get("allowed").asBoolean()).isFalse();
        assertThat(guest.post(guest.base + "/rating", "{\"stars\": 1}").code()).isEqualTo("already_rated");
    }

    @Test
    void aPhoneCanStillRateAfterStaffCloseTheTable() {
        GuestPhone friend = new GuestPhone(1).join();
        served("Butter Chicken", 1);
        pay("PAYMENT", 44100);
        assertThat(staff.post("/api/staff/tables/" + tableId(1) + "/close", null).status()).isEqualTo(200);

        JsonNode state = friend.state();
        assertThat(state.get("guest").isNull()).isTrue();
        assertThat(state.get("pastVisit").get("rating").get("allowed").asBoolean()).isTrue();
        assertThat(state.get("pastVisit").get("bill").get("totalPaise").asLong()).isEqualTo(44100);
        assertThat(state.get("pastVisit").get("items").get(0).get("name").asString()).isEqualTo("Butter Chicken");
        assertThat(friend.post(friend.base + "/rating", "{\"stars\": 5, \"comment\": \"Great\"}").status()).isEqualTo(200);
        assertThat(friend.state().get("pastVisit").get("rating").get("stars").asInt()).isEqualTo(5);

        GuestPhone noCookie = new GuestPhone(1);
        assertThat(noCookie.post(noCookie.base + "/rating", "{\"stars\": 1}").status()).isEqualTo(403);
        assertThat(count("rating")).isEqualTo(1);
    }
}
