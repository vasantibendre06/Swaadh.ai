package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class AccessTest extends AppTest {

    @Test
    void aClosedTableCannotBeJoinedOrOrderedFrom() {
        GuestPhone guest = new GuestPhone(1);
        assertThat(guest.state().get("open").asBoolean()).isFalse();
        assertThat(guest.post(guest.base + "/join", null).code()).isEqualTo("table_closed");
        assertThat(guest.add("Garlic Naan", 1).status()).isEqualTo(403);
    }

    @Test
    void aGuestSeesAndChangesOnlyTheirOwnTable() {
        openTable(1);
        openTable(2);
        GuestPhone one = new GuestPhone(1).join();
        GuestPhone two = new GuestPhone(2).join();
        one.add("Butter Chicken", 1);
        long line = one.state().get("cart").get("lines").get(0).get("id").asLong();

        // Table 2's cookie used on table 1's address.
        GuestPhone intruder = new GuestPhone(1);
        intruder.cookie = two.cookie;
        JsonNode seen = intruder.state();
        assertThat(seen.get("cart").isNull()).isTrue();
        assertThat(seen.get("bill").isNull()).isTrue();
        assertThat(intruder.add("Garlic Naan", 1).status()).isEqualTo(403);
        assertThat(intruder.place(1, 1).status()).isEqualTo(403);

        // Table 1's cart line used through table 2's own address.
        assertThat(two.send("DELETE", two.base + "/cart/" + line, null).status()).isEqualTo(404);
        assertThat(two.send("PATCH", two.base + "/cart/" + line, "{\"quantity\": 9}").status()).isEqualTo(404);
        assertThat(one.state().get("cart").get("lines").get(0).get("quantity").asInt()).isEqualTo(1);
    }

    @Test
    void aPhoneFromAnEarlierVisitIsLockedOut() {
        openTable(1);
        GuestPhone old = new GuestPhone(1).join();
        old.add("Garlic Naan", 1);
        assertThat(signedIn("staff", "2222").post("/api/staff/tables/" + tableId(1) + "/close", null).status()).isEqualTo(200);
        openTable(1);
        assertThat(old.state().get("cart").isNull()).isTrue();
        assertThat(old.add("Garlic Naan", 1).status()).isEqualTo(403);
    }

    @Test
    void aMadeUpTableCodeIsRefused() {
        assertThat(new Client().get("/api/tables/not-a-table").status()).isEqualTo(404);
    }

    @Test
    void aTableWithAnUnpaidBillStaysOpen() {
        openTable(1);
        GuestPhone guest = new GuestPhone(1).join();
        guest.add("Garlic Naan", 1);
        guest.place();
        Client staff = signedIn("staff", "2222");
        assertThat(staff.post("/api/staff/tables/" + tableId(1) + "/close", null).code()).isEqualTo("in_progress");
        assertThat(staff.post("/api/staff/tables/" + tableId(1) + "/open", null).code()).isEqualTo("already_open");
    }

    @Test
    void kitchenAndStaffNeedTheirOwnPin() {
        Client nobody = new Client();
        assertThat(nobody.get("/api/kitchen/board").status()).isEqualTo(401);
        assertThat(nobody.get("/api/staff/tables").status()).isEqualTo(401);
        assertThat(nobody.post("/api/staff/tables/1/open", null).status()).isEqualTo(401);
        // Odd spellings of the address must not slip past the check.
        assertThat(nobody.get("/api/staff/sign-in/../tables").status()).isNotEqualTo(200);
        assertThat(nobody.get("/api//staff/tables").status()).isNotEqualTo(200);
        assertThat(nobody.get("/api/staff;x=1/tables").status()).isNotEqualTo(200);

        assertThat(signedIn("kitchen", "1111").get("/api/staff/tables").status()).isEqualTo(403);
        assertThat(signedIn("staff", "2222").get("/api/kitchen/board").status()).isEqualTo(403);
        assertThat(signedIn("staff", "2222").get("/api/staff/owner/sales").status()).isEqualTo(403);
        assertThat(signedIn("staff", "9999").get("/api/staff/tables").status()).isEqualTo(200);
        assertThat(nobody.post("/api/kitchen/sign-in", pinJson(CODE, "2222")).status()).isEqualTo(401);
    }

    @Test
    void wrongPinsAreLimitedAndSigningOutWorks() {
        Client staff = signedIn("staff", "2222");
        staff.send("DELETE", "/api/staff/sign-in", null);
        assertThat(staff.get("/api/staff/tables").status()).isEqualTo(401);

        Client guesser = new Client();
        for (int i = 0; i < 5; i++) {
            assertThat(guesser.post("/api/staff/sign-in", pinJson(CODE, "000" + i)).status()).isEqualTo(401);
        }
        assertThat(guesser.post("/api/staff/sign-in", pinJson(CODE, "2222")).status()).isEqualTo(429);
        assertThat(guesser.post("/api/kitchen/sign-in", pinJson(CODE, "1111")).status()).isEqualTo(200);
    }

    @Test
    void aSignedOutLiveUpdateStreamGetsAPlainNotSignedIn() throws Exception {
        java.net.http.HttpResponse<String> reply = HTTP.send(java.net.http.HttpRequest.newBuilder(
                java.net.URI.create("http://localhost:" + port + "/api/staff/events")).header("Accept", "text/event-stream").build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
        org.assertj.core.api.Assertions.assertThat(reply.statusCode()).isEqualTo(401);
    }
}
