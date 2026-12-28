package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Runs the whole app and talks to it over HTTP, the way the web apps do. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
abstract class AppTest {
    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate db;
    @Autowired
    JsonMapper json;

    static final HttpClient HTTP = HttpClient.newHttpClient();

    static final String CODE = "swaadh-kitchen";
    /** The PIN hashes are slow to make on purpose, so the tests make them once. */
    static final String STAFF_PIN_HASH = ai.swaadh.common.Passwords.hash("2222");
    static final String KITCHEN_PIN_HASH = ai.swaadh.common.Passwords.hash("1111");

    /** The sample restaurant's development owner, from the sample data file. */
    JsonNode sampleOwner() {
        try (var in = getClass().getResourceAsStream("/sample-data/restaurant.json")) {
            return json.readTree(in).get("owner");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    long sampleRestaurant() {
        return db.queryForObject("select id from restaurant where code = ?", Long.class, CODE);
    }

    @BeforeEach
    void clean() {
        for (String table : new String[] {"dish_image", "rating", "complaint", "return_request", "chat_entry", "payment", "service_request", "change_request", "order_item", "customer_order", "cart_item", "guest", "table_session",
                "sign_in", "pin_attempt"}) {
            db.update("delete from " + table);
        }
        // Restaurants made by a test go; the sample one goes back to how it started.
        long sample = sampleRestaurant();
        db.update("delete from dish where restaurant_id <> ?", sample);
        db.update("delete from category where restaurant_id <> ?", sample);
        db.update("delete from dining_table where restaurant_id <> ?", sample);
        db.update("delete from owner_account where restaurant_id <> ?", sample);
        db.update("delete from restaurant where id <> ?", sample);
        db.update("delete from dining_table where restaurant_id = ? and table_number > 8", sample);
        db.update("update restaurant set name = 'Swaadh Kitchen', tax_basis_points = 500, staff_pin_hash = ?, kitchen_pin_hash = ? where id = ?",
                STAFF_PIN_HASH, KITCHEN_PIN_HASH, sample);
        db.update("delete from dish where name like 'Test %'");
        db.update("update dish set image_version = null");
        db.update("update dish set available = true");
        db.update("update dish set price_paise = 42000 where name = 'Butter Chicken'");
        db.update("delete from category where restaurant_id = ? and not exists (select 1 from dish d where d.category_id = category.id)", sample);
    }

    record Reply(int status, JsonNode body) {
        String code() {
            return body.path("code").asString();
        }
    }

    /** A browser that remembers one cookie. */
    class Client {
        String cookie = "";

        Reply send(String method, String path, String body) {
            try {
                HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Content-Type", "application/json")
                        .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                                : HttpRequest.BodyPublishers.ofString(body));
                if (!cookie.isEmpty()) {
                    request.header("Cookie", cookie);
                }
                HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
                response.headers().firstValue("Set-Cookie").ifPresent(value -> cookie = value.split(";")[0]);
                return new Reply(response.statusCode(),
                        response.body().isEmpty() ? json.createObjectNode() : json.readTree(response.body()));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        Reply get(String path) {
            return send("GET", path, null);
        }

        /** Sends raw bytes, such as a photo, and returns the status, headers and body. */
        HttpResponse<byte[]> sendBytes(String method, String path, String contentType, byte[] body) {
            try {
                HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                                : HttpRequest.BodyPublishers.ofByteArray(body));
                if (contentType != null) {
                    request.header("Content-Type", contentType);
                }
                if (!cookie.isEmpty()) {
                    request.header("Cookie", cookie);
                }
                return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        Reply post(String path, String body) {
            return send("POST", path, body);
        }
    }

    class GuestPhone extends Client {
        final String base;

        GuestPhone(int tableNumber) {
            base = "/api/tables/" + qr(tableNumber);
        }

        GuestPhone(String qrToken) {
            base = "/api/tables/" + qrToken;
        }

        GuestPhone join() {
            assertThat(post(base + "/join", null).status()).isEqualTo(200);
            return this;
        }

        JsonNode state() {
            return get(base).body();
        }

        Reply add(String dish, int quantity) {
            return add(dish, quantity, "", "");
        }

        Reply add(String dish, int quantity, String preferences, String note) {
            return post(base + "/cart", """
                    {"dishId": %d, "quantity": %d, "preferences": [%s], "note": "%s"}"""
                    .formatted(dish(dish), quantity, preferences, note));
        }

        Reply place() {
            JsonNode cart = state().get("cart");
            return place(cart.get("version").asLong(), cart.get("bill").get("totalPaise").asLong());
        }

        Reply place(long version, long total) {
            return post(base + "/orders", "{\"cartVersion\": %d, \"totalPaise\": %d}".formatted(version, total));
        }
    }

    /** "9999" stands for the sample restaurant's owner, who signs in with email and password. */
    Client signedIn(String app, String pin) {
        if (pin.equals("9999")) {
            return owner(sampleOwner().get("email").asString(), sampleOwner().get("password").asString());
        }
        Client client = new Client();
        assertThat(client.post("/api/" + app + "/sign-in", pinJson(CODE, pin)).status()).isEqualTo(200);
        return client;
    }

    Client owner(String email, String password) {
        Client client = new Client();
        Reply reply = client.post("/api/staff/sign-in/owner", json.createObjectNode().put("email", email)
                .put("password", password).toString());
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
        return client;
    }

    String pinJson(String code, String pin) {
        return json.createObjectNode().put("code", code).put("pin", pin).toString();
    }

    void openTable(int number) {
        assertThat(signedIn("staff", "2222").post("/api/staff/tables/" + tableId(number) + "/open", null).status())
                .isEqualTo(200);
    }

    long tableId(int number) {
        return db.queryForObject("select id from dining_table where table_number = ? and restaurant_id = ?", Long.class,
                number, sampleRestaurant());
    }

    String qr(int number) {
        return db.queryForObject("select qr_token from dining_table where table_number = ? and restaurant_id = ?", String.class,
                number, sampleRestaurant());
    }

    long dish(String name) {
        return db.queryForObject("select id from dish where name = ? and restaurant_id = ?", Long.class, name, sampleRestaurant());
    }

    int count(String table) {
        return db.queryForObject("select count(*) from " + table, Integer.class);
    }
}
