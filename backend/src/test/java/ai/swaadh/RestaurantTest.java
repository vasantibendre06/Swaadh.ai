package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Owners create restaurants, and each restaurant sees only its own tables, menu, orders and figures. */
class RestaurantTest extends AppTest {
    static final String PASSWORD = "chai-and-samosa-42";

    ObjectNode signUp(String name, String email) {
        ObjectNode form = json.createObjectNode().put("ownerName", "Asha Rao").put("email", email).put("password", PASSWORD)
                .put("tables", 4).put("staffPin", "4321").put("kitchenPin", "8765");
        form.putObject("restaurant").put("name", name).put("kind", "CAFE").put("area", "Baner").put("city", "Pune")
                .put("taxPercent", 5);
        return form;
    }

    Client newRestaurant(String name, String email) {
        Client owner = new Client();
        Reply reply = owner.post("/api/staff/sign-up", signUp(name, email).toString());
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
        assertThat(reply.body().get("role").asString()).isEqualTo("OWNER");
        return owner;
    }

    long table(Client client, int number) {
        for (JsonNode t : client.get("/api/staff/tables").body()) {
            if (t.get("number").asInt() == number) {
                return t.get("id").asLong();
            }
        }
        throw new AssertionError("no table " + number);
    }

    @Test
    void anOwnerCreatesARestaurantAndIsSignedIn() {
        Client owner = newRestaurant("Chai Corner", "asha@example.com");
        JsonNode settings = owner.get("/api/staff/owner/restaurant").body();
        assertThat(settings.get("code").asString()).isEqualTo("chai-corner");
        assertThat(settings.get("tables").asInt()).isEqualTo(4);
        assertThat(settings.get("kind").asString()).isEqualTo("CAFE");
        assertThat(owner.get("/api/staff/tables").body().size()).isEqualTo(4);
        assertThat(owner.get("/api/staff/menu").body().size()).as("a new restaurant starts with an empty menu").isZero();
        assertThat(owner.get("/api/staff/qr-codes").body().get("restaurant").asString()).isEqualTo("Chai Corner");

        // Its staff and kitchen sign in with its code and their PINs, and its owner with email and password.
        Client staff = new Client();
        assertThat(staff.post("/api/staff/sign-in", pinJson("chai-corner", "4321")).status()).isEqualTo(200);
        assertThat(staff.get("/api/staff/sign-in").body().get("restaurant").asString()).isEqualTo("Chai Corner");
        assertThat(new Client().post("/api/kitchen/sign-in", pinJson("Chai-Corner ", "8765")).status()).isEqualTo(200);
        assertThat(owner("ASHA@example.com", PASSWORD).get("/api/staff/owner/restaurant").status()).isEqualTo(200);

        // A second restaurant with the same name gets its own code.
        Client other = newRestaurant("Chai Corner", "ravi@example.com");
        assertThat(other.get("/api/staff/owner/restaurant").body().get("code").asString()).isEqualTo("chai-corner-2");
    }

    @Test
    void signUpChecksWhatItIsGiven() {
        newRestaurant("Chai Corner", "asha@example.com");
        assertThat(new Client().post("/api/staff/sign-up", signUp("Another", "asha@example.com").toString()).code())
                .isEqualTo("email_taken");
        assertThat(new Client().post("/api/staff/sign-up", signUp("Another", "b@example.com").put("password", "short").toString())
                .status()).isEqualTo(400);
        assertThat(new Client().post("/api/staff/sign-up", signUp("Another", "c@example.com").put("kitchenPin", "4321").toString())
                .status()).as("the same PIN for staff and kitchen").isEqualTo(400);
        assertThat(new Client().post("/api/staff/sign-up", signUp("Another", "not-an-email").toString()).status()).isEqualTo(400);
        assertThat(new Client().post("/api/staff/sign-up", signUp("Another", "d@example.com").put("tables", 0).toString())
                .status()).isEqualTo(400);
        assertThat(count("restaurant")).isEqualTo(2);
    }

    @Test
    void oneRestaurantCanNeverReachAnothers() {
        Client mine = newRestaurant("Chai Corner", "asha@example.com");
        long theirTable = tableId(1);
        long theirDish = dish("Butter Chicken");
        openTable(1);
        GuestPhone theirGuest = new GuestPhone(1).join();
        theirGuest.add("Butter Chicken", 1);
        long theirOrder = theirGuest.place().body().get("orderId").asLong();
        theirGuest.post(theirGuest.base + "/requests", "{\"kind\": \"CALL_STAFF\"}");

        assertThat(mine.get("/api/staff/tables/" + theirTable).status()).isEqualTo(404);
        assertThat(mine.post("/api/staff/tables/" + theirTable + "/open", null).status()).isEqualTo(404);
        assertThat(mine.post("/api/staff/tables/" + theirTable + "/close", null).status()).isEqualTo(404);
        assertThat(mine.post("/api/staff/tables/" + theirTable + "/payments", """
                {"kind": "PAYMENT", "method": "CASH", "amountPaise": 100}""").status()).isEqualTo(404);
        assertThat(mine.post("/api/staff/orders/" + theirOrder + "/served", "{\"idChecked\": true}").status()).isEqualTo(404);
        assertThat(mine.post("/api/staff/dishes/" + theirDish + "/availability", "{\"available\": false}").status()).isEqualTo(404);
        assertThat(mine.get("/api/staff/requests").body().size()).isZero();
        assertThat(mine.get("/api/staff/menu").body().size()).isZero();
        assertThat(mine.get("/api/staff/owner/sales").body().get("today").get("netPaise").asLong()).isZero();
        assertThat(mine.get("/api/staff/owner/sales").body().get("openNow").get("tables").asInt()).isZero();
        assertThat(db.queryForObject("select available from dish where id = ?", Boolean.class, theirDish)).isTrue();

        Client myKitchen = new Client();
        myKitchen.post("/api/kitchen/sign-in", pinJson("chai-corner", "8765"));
        assertThat(myKitchen.get("/api/kitchen/board").body().get("tickets").size()).isZero();
        assertThat(myKitchen.post("/api/kitchen/orders/" + theirOrder + "/start", "{\"minutes\": 10}").status()).isEqualTo(404);
        assertThat(signedIn("kitchen", "1111").get("/api/kitchen/board").body().get("tickets").size()).isEqualTo(1);

        // A guest at my table can't order the other restaurant's dishes.
        long myTable = table(mine, 1);
        assertThat(mine.post("/api/staff/tables/" + myTable + "/open", null).status()).isEqualTo(200);
        String myQr = db.queryForObject("select qr_token from dining_table where id = ?", String.class, myTable);
        GuestPhone myGuest = new GuestPhone(myQr).join();
        assertThat(myGuest.get(myGuest.base + "/menu").body().size()).isZero();
        assertThat(myGuest.post(myGuest.base + "/cart", "{\"dishId\": " + theirDish + ", \"quantity\": 1, \"preferences\": [], \"note\": \"\"}")
                .status()).isEqualTo(404);

        // My PINs don't open the other restaurant, and its PINs don't open mine.
        assertThat(new Client().post("/api/staff/sign-in", pinJson(CODE, "4321")).status()).isEqualTo(401);
        assertThat(new Client().post("/api/staff/sign-in", pinJson("chai-corner", "2222")).status()).isEqualTo(401);
    }

    @Test
    void dishNamesAndTableNumbersAreOnlyUniqueWithinARestaurant() {
        Client mine = newRestaurant("Chai Corner", "asha@example.com");
        long section = mine.post("/api/staff/owner/categories", "{\"name\": \"Mains\"}").body().get("id").asLong();
        Reply added = mine.post("/api/staff/owner/dishes", """
                {"categoryId": %d, "name": "Butter Chicken", "description": "Ours", "taste": "Rich", "price": 350,
                 "vegetarian": false, "spiceLevel": 1, "ingredients": ["chicken"], "allergens": ["milk"], "preferences": [],
                 "prepMinutes": 20, "alcohol": false, "available": true}""".formatted(section));
        assertThat(added.status()).as(added.body().toString()).isEqualTo(200);
        assertThat(mine.get("/api/staff/menu").body().get(0).get("dishes").get(0).get("pricePaise").asLong()).isEqualTo(35000);
        assertThat(db.queryForObject("select price_paise from dish where id = ?", Long.class, dish("Butter Chicken")))
                .as("the other restaurant's dish is untouched").isEqualTo(42000);

        long theirSection = db.queryForObject("select min(id) from category where restaurant_id = ?", Long.class, sampleRestaurant());
        assertThat(mine.post("/api/staff/owner/dishes", """
                {"categoryId": %d, "name": "Sneaky", "description": "x", "taste": "x", "price": 1, "vegetarian": true,
                 "spiceLevel": 0, "ingredients": ["x"], "allergens": [], "preferences": [], "prepMinutes": 1,
                 "alcohol": false, "available": true}""".formatted(theirSection)).status()).as("not my section").isEqualTo(400);

        assertThat(mine.post("/api/staff/owner/tables", "{\"count\": 2}").status()).isEqualTo(200);
        assertThat(mine.get("/api/staff/tables").body().size()).isEqualTo(6);
        assertThat(mine.get("/api/staff/tables").body().get(5).get("number").asInt()).isEqualTo(6);
    }

    @Test
    void newPinsSignOutTheDevicesThatUsedTheOldOnes() {
        Client owner = newRestaurant("Chai Corner", "asha@example.com");
        Client staff = new Client();
        staff.post("/api/staff/sign-in", pinJson("chai-corner", "4321"));
        Client kitchen = new Client();
        kitchen.post("/api/kitchen/sign-in", pinJson("chai-corner", "8765"));
        assertThat(owner.send("PUT", "/api/staff/owner/pins", "{\"staffPin\": \"5555\"}").status()).isEqualTo(200);
        assertThat(staff.get("/api/staff/tables").status()).isEqualTo(401);
        assertThat(kitchen.get("/api/kitchen/board").status()).as("the kitchen PIN didn't change").isEqualTo(200);
        assertThat(new Client().post("/api/staff/sign-in", pinJson("chai-corner", "5555")).status()).isEqualTo(200);
        assertThat(owner.send("PUT", "/api/staff/owner/pins", "{\"kitchenPin\": \"5555\"}").status())
                .as("same as the staff PIN").isEqualTo(400);
        assertThat(staff.send("PUT", "/api/staff/owner/pins", "{\"staffPin\": \"1234\"}").status()).isEqualTo(401);
        assertThat(signedIn("staff", "2222").send("PUT", "/api/staff/owner/pins", "{\"staffPin\": \"1234\"}").status())
                .as("staff can't change PINs").isEqualTo(403);
    }

    @Test
    void theOwnerEditsTheProfile() {
        Client owner = newRestaurant("Chai Corner", "asha@example.com");
        assertThat(owner.send("PUT", "/api/staff/owner/restaurant", """
                {"name": "Chai Corner & Bakes", "kind": "BAKERY", "area": "Aundh", "city": "Pune", "taxPercent": 12}""")
                .status()).isEqualTo(200);
        JsonNode settings = owner.get("/api/staff/owner/restaurant").body();
        assertThat(settings.get("name").asString()).isEqualTo("Chai Corner & Bakes");
        assertThat(settings.get("taxPercent").asInt()).isEqualTo(12);
        assertThat(settings.get("code").asString()).as("the code stays, so devices keep working").isEqualTo("chai-corner");
        assertThat(owner.send("PUT", "/api/staff/owner/restaurant", """
                {"name": "X", "kind": "CAFE", "area": "A", "city": "B", "taxPercent": 50}""").status()).isEqualTo(400);
    }

    @Test
    void wrongPasswordsAreLimited() {
        newRestaurant("Chai Corner", "asha@example.com");
        Client guesser = new Client();
        for (int i = 0; i < 5; i++) {
            assertThat(guesser.post("/api/staff/sign-in/owner", "{\"email\": \"asha@example.com\", \"password\": \"guess" + i + "\"}")
                    .status()).isEqualTo(401);
        }
        assertThat(guesser.post("/api/staff/sign-in/owner", "{\"email\": \"asha@example.com\", \"password\": \"" + PASSWORD + "\"}")
                .status()).isEqualTo(429);
        assertThat(new Client().post("/api/staff/sign-in/owner", "{\"email\": \"nobody@example.com\", \"password\": \"x\"}")
                .body().get("message").asString()).isEqualTo("Wrong email or password.");
    }
}
