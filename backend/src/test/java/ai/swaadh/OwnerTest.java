package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** The owner's figures, checked against amounts worked out by hand. */
class OwnerTest extends AppTest {
    Client kitchen;
    Client staff;
    Client owner;

    @BeforeEach
    void setUp() {
        kitchen = signedIn("kitchen", "1111");
        staff = signedIn("staff", "2222");
        owner = signedIn("staff", "9999");
    }

    GuestPhone at(int table) {
        openTable(table);
        return new GuestPhone(table).join();
    }

    long serve(GuestPhone guest) {
        long order = guest.place().body().get("orderId").asLong();
        cookAndServe(order);
        return order;
    }

    void cookAndServe(long order) {
        kitchen.post("/api/kitchen/orders/" + order + "/start", "{\"minutes\": 5}");
        kitchen.post("/api/kitchen/orders/" + order + "/ready", null);
        assertThat(staff.post("/api/staff/orders/" + order + "/served", "{\"idChecked\": true}").status()).isEqualTo(200);
    }

    void pay(int table, String kind, String method, long paise) {
        assertThat(staff.post("/api/staff/tables/" + tableId(table) + "/payments",
                "{\"kind\": \"%s\", \"method\": \"%s\", \"amountPaise\": %d}".formatted(kind, method, paise)).status())
                .isEqualTo(200);
    }

    void close(int table) {
        assertThat(staff.post("/api/staff/tables/" + tableId(table) + "/close", null).status()).isEqualTo(200);
    }

    long firstItem(GuestPhone guest, String dish) {
        for (JsonNode order : guest.state().get("orders")) {
            for (JsonNode line : order.get("items")) {
                if (line.get("name").asString().equals(dish)) {
                    return line.get("id").asLong();
                }
            }
        }
        throw new AssertionError(dish);
    }

    void approved(GuestPhone guest, String dish, String kind) {
        guest.post(guest.base + "/items/" + firstItem(guest, dish) + "/return",
                "{\"kind\": \"%s\", \"quantity\": 1, \"reason\": \"not right\"}".formatted(kind));
        long id = staff.get("/api/staff/returns").body().get(0).get("id").asLong();
        assertThat(staff.post("/api/staff/returns/" + id, "{\"approve\": true}").status()).isEqualTo(200);
    }

    JsonNode report() {
        Reply reply = owner.get("/api/staff/owner/sales?days=7");
        assertThat(reply.status()).isEqualTo(200);
        return reply.body();
    }

    /**
     * Table 1: butter chicken and 2 naan, ₹609 in cash, rated 4 stars, closed.
     * Table 2: butter chicken, ₹441 by UPI, returned and refunded ₹441 to a card, closed: it paid nothing in the end.
     * Table 3: 1 naan, remade for free, still open and unpaid (₹84).
     */
    void aDayOfTrade() {
        GuestPhone one = at(1);
        one.add("Butter Chicken", 1);
        one.add("Garlic Naan", 2);
        serve(one);
        pay(1, "PAYMENT", "CASH", 60900);
        one.post(one.base + "/rating", "{\"stars\": 4, \"comment\": \"Great naan\"}");
        close(1);

        GuestPhone two = at(2);
        two.add("Butter Chicken", 1);
        serve(two);
        pay(2, "PAYMENT", "UPI", 44100);
        approved(two, "Butter Chicken", "RETURN");
        pay(2, "REFUND", "CARD", 44100);
        close(2);

        GuestPhone three = at(3);
        three.add("Garlic Naan", 1);
        serve(three);
        approved(three, "Garlic Naan", "REMAKE");
        cookAndServe(three.state().get("orders").get(1).get("id").asLong());
    }

    @Test
    void theSummaryAndWhatGuestsSayAboutDishes() {
        aDayOfTrade();
        JsonNode report = report();
        JsonNode summary = report.get("summary");
        assertThat(summary.get("bestSeller").get("name").asString()).isEqualTo("Garlic Naan");
        assertThat(summary.get("bestSeller").get("quantity").asInt()).isEqualTo(3);
        long most = 0;
        String earner = "";
        for (JsonNode dish : report.get("topDishes")) {
            if (dish.get("revenuePaise").asLong() > most) {
                most = dish.get("revenuePaise").asLong();
                earner = dish.get("name").asString();
            }
        }
        assertThat(summary.get("topEarner").get("name").asString()).isEqualTo(earner);
        assertThat(summary.get("notSold").toString()).doesNotContain("Garlic Naan").doesNotContain("Butter Chicken");
        assertThat(summary.get("notSold").size()).isPositive();
        assertThat(summary.get("bestDay").get("netPaise").asLong()).isEqualTo(60900);

        java.util.Map<String, JsonNode> talk = new java.util.HashMap<>();
        report.get("dishTalk").forEach(d -> talk.put(d.get("dish").asString(), d));
        assertThat(talk.get("Garlic Naan").get("praised").asInt()).as("\"Great naan\" in a rating").isEqualTo(1);
        assertThat(talk.get("Garlic Naan").get("complaints").asInt()).as("sent back to be remade").isEqualTo(1);
        assertThat(talk.get("Butter Chicken").get("complaints").asInt()).as("returned").isEqualTo(1);
        assertThat(talk.get("Butter Chicken").get("quotes").get(0).get("source").asString()).isEqualTo("RETURN");
        assertThat(summary.get("mostPraised").asString()).isEqualTo("Garlic Naan");
        assertThat(summary.get("remarksRead").asInt()).isEqualTo(3);
    }

    @Test
    void todaysFiguresMatchTheBills() {
        aDayOfTrade();
        JsonNode report = report();
        JsonNode today = report.get("today");
        assertThat(today.get("salesPaise").asLong()).isEqualTo(105000);
        assertThat(today.get("refundsPaise").asLong()).isEqualTo(44100);
        assertThat(today.get("netPaise").asLong()).isEqualTo(60900);
        assertThat(today.get("byMethod").get("CASH").asLong()).isEqualTo(60900);
        assertThat(today.get("byMethod").get("UPI").asLong()).isEqualTo(44100);
        assertThat(today.get("byMethod").get("CARD").asLong()).isEqualTo(-44100);
        assertThat(today.get("visits").asInt()).as("table 2 paid nothing in the end").isEqualTo(1);
        assertThat(today.get("averageBillPaise").asLong()).isEqualTo(60900);
        assertThat(report.get("week").get("netPaise").asLong()).isEqualTo(60900);

        JsonNode top = report.get("topDishes");
        assertThat(top.get(0).get("name").asString()).isEqualTo("Garlic Naan");
        assertThat(top.get(0).get("quantity").asInt()).as("the free remake doesn't count").isEqualTo(3);
        assertThat(top.get(0).get("revenuePaise").asLong()).isEqualTo(24000);
        assertThat(top.get(1).get("name").asString()).isEqualTo("Butter Chicken");
        assertThat(top.get(1).get("quantity").asInt()).as("the returned one doesn't count").isEqualTo(1);

        JsonNode returns = report.get("returns");
        assertThat(returns.get("returned").asInt()).isEqualTo(1);
        assertThat(returns.get("remade").asInt()).isEqualTo(1);
        assertThat(returns.get("exchanged").asInt()).isZero();
        assertThat(returns.get("offTheBillPaise").asLong()).isEqualTo(44100);
        assertThat(returns.get("recent").get(0).get("table").asInt()).isEqualTo(3);

        JsonNode ratings = report.get("ratings");
        assertThat(ratings.get("count").asInt()).isEqualTo(1);
        assertThat(ratings.get("average").asDouble()).isEqualTo(4.0);
        assertThat(ratings.get("byStars").get(3).asInt()).isEqualTo(1);
        assertThat(ratings.get("recent").get(0).get("comment").asString()).isEqualTo("Great naan");
        assertThat(ratings.get("recent").get(0).get("table").asInt()).isEqualTo(1);

        assertThat(report.get("openNow").get("tables").asInt()).isEqualTo(1);
        assertThat(report.get("openNow").get("unpaidPaise").asLong()).isEqualTo(8400);
        assertThat(report.get("days").size()).isEqualTo(7);
        assertThat(report.get("days").get(6).get("netPaise").asLong()).isEqualTo(60900);
    }

    @Test
    void earlierDaysCountInTheWeekButNotToday() {
        aDayOfTrade();
        // Table 1's visit happened three days ago; another visit eight days ago is outside the week.
        db.update("update payment set recorded_at = recorded_at - interval '3' day where kind = 'PAYMENT' and method = 'CASH'");
        db.update("update table_session set closed_at = closed_at - interval '3' day where table_id = ?", tableId(1));
        GuestPhone old = at(4);
        old.add("Dal Makhani", 1);
        serve(old);
        long due = old.state().get("duePaise").asLong();
        pay(4, "PAYMENT", "CASH", due);
        close(4);
        db.update("update payment set recorded_at = recorded_at - interval '8' day where amount_paise = ?", due);
        db.update("update table_session set closed_at = closed_at - interval '8' day where table_id = ?", tableId(4));

        JsonNode report = report();
        assertThat(report.get("today").get("netPaise").asLong()).as("UPI in, card refund out").isZero();
        assertThat(report.get("today").get("visits").asInt()).isZero();
        assertThat(report.get("week").get("netPaise").asLong()).isEqualTo(60900);
        assertThat(report.get("week").get("visits").asInt()).isEqualTo(1);
        assertThat(report.get("days").get(3).get("netPaise").asLong()).isEqualTo(60900);
        assertThat(report.get("days").get(3).get("visits").asInt()).isEqualTo(1);
    }

    @Test
    void thirtyDaysComparesWithTheThirtyBeforeAndCountsBusyHours() {
        aDayOfTrade();
        db.update("update payment set recorded_at = recorded_at - interval '20' day where method = 'CASH'");
        JsonNode week = report();
        assertThat(week.get("week").get("netPaise").asLong()).isZero();
        assertThat(week.get("previousNetPaise").asLong()).as("20 days ago is before the previous 7 days too").isZero();
        JsonNode month = owner.get("/api/staff/owner/sales?days=30").body();
        assertThat(month.get("periodDays").asInt()).isEqualTo(30);
        assertThat(month.get("days").size()).isEqualTo(30);
        assertThat(month.get("week").get("netPaise").asLong()).isEqualTo(60900);
        db.update("update payment set recorded_at = recorded_at - interval '25' day where method = 'CASH'");
        JsonNode later = owner.get("/api/staff/owner/sales?days=30").body();
        assertThat(later.get("week").get("netPaise").asLong()).isZero();
        assertThat(later.get("previousNetPaise").asLong()).as("45 days ago is in the 30 before").isEqualTo(60900);
        int orders = 0;
        for (JsonNode hour : month.get("busiestHours")) {
            orders += hour.get("orders").asInt();
        }
        assertThat(orders).as("3 guest orders; the remake isn't counted").isEqualTo(3);
        assertThat(owner.get("/api/staff/owner/sales?days=12").status()).isEqualTo(400);
    }

    @Test
    void onlyTheOwnerCanSeeTheFigures() {
        assertThat(staff.get("/api/staff/owner/sales").status()).isEqualTo(403);
        assertThat(kitchen.get("/api/staff/owner/sales").status()).isIn(401, 403);
        assertThat(new Client().get("/api/staff/owner/sales").status()).isEqualTo(401);
        JsonNode empty = report();
        assertThat(empty.get("today").get("netPaise").asLong()).isZero();
        assertThat(empty.get("ratings").get("average").isNull()).isTrue();
        assertThat(empty.get("timeZone").asString()).isEqualTo("Asia/Kolkata");
    }
}
