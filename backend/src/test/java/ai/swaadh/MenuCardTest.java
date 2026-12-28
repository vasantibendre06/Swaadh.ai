package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import tools.jackson.databind.JsonNode;

/** Reading a printed menu: the AI drafts, the owner checks, and only then do dishes reach guests. */
@Import(WaiterTest.Scripted.class)
class MenuCardTest extends AppTest {
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};

    @Autowired
    WaiterTest.ScriptedModel model;
    Client owner;

    @BeforeEach
    void setUp() {
        model.ready = true;
        model.pictureAnswer = null;
        owner = signedIn("staff", "9999");
    }

    JsonNode read() {
        HttpResponse<byte[]> reply = owner.sendBytes("POST", "/api/staff/owner/menu/read", "image/jpeg", JPEG);
        assertThat(reply.statusCode()).as(new String(reply.body())).isEqualTo(200);
        return json.readTree(new String(reply.body()));
    }

    @Test
    void theDraftKeepsOnlyWhatWasReadAndAddsNothingByItself() {
        model.pictureAnswer = """
                {"items": [
                  {"section": "Hot drinks", "name": "Masala Chai", "price": 40, "description": "Ginger and cardamom", "vegetarian": true, "alcohol": false},
                  {"section": "Hot drinks", "name": "Filter Coffee", "price": "₹60", "vegetarian": true},
                  {"section": "Snacks", "name": "Bun Maska", "price": null, "vegetarian": null},
                  {"section": "Bar", "name": "Kingfisher (650 ml)", "price": 320, "alcohol": true},
                  {"name": "", "price": 10}
                ]}""";
        int before = count("dish");
        JsonNode items = read().get("items");
        assertThat(items.size()).isEqualTo(4);
        assertThat(items.get(1).get("price").asInt()).isEqualTo(60);
        assertThat(items.get(2).get("price").isNull()).as("an unreadable price stays empty").isTrue();
        assertThat(items.get(3).get("alcohol").asBoolean()).isTrue();
        assertThat(count("dish")).as("reading saves nothing").isEqualTo(before);
    }

    @Test
    void theOwnerAddsTheCheckedLines() {
        Reply added = owner.post("/api/staff/owner/menu/import", """
                {"items": [
                  {"section": "Hot drinks", "name": "Masala Chai", "price": 40, "description": "Ginger and cardamom", "vegetarian": true, "alcohol": false},
                  {"section": "Hot drinks", "name": "Filter Coffee", "price": 60, "vegetarian": true},
                  {"section": "Mains", "name": "Butter Chicken", "price": 400, "vegetarian": false}
                ]}""");
        assertThat(added.status()).as(added.body().toString()).isEqualTo(200);
        assertThat(added.body().get("added").asInt()).isEqualTo(2);
        assertThat(added.body().get("skipped").get(0).asString()).as("already on the menu").isEqualTo("Butter Chicken");
        long chai = dish("Masala Chai");
        assertThat(db.queryForObject("select price_paise from dish where id = ?", Long.class, chai)).isEqualTo(4000);
        assertThat(db.queryForObject("select count(*) from category where name = 'Hot drinks'", Integer.class)).isEqualTo(1);
        openTable(1);
        GuestPhone guest = new GuestPhone(1).join();
        assertThat(guest.add("Masala Chai", 2).status()).as("guests can order it at once").isEqualTo(200);
        db.update("delete from cart_item");
        db.update("delete from dish where name in ('Masala Chai', 'Filter Coffee')");
        db.update("delete from category where name = 'Hot drinks'");
    }

    @Test
    void everyLineNeedsAPriceAndADietBeforeItIsAdded() {
        assertThat(owner.post("/api/staff/owner/menu/import", """
                {"items": [{"section": "Snacks", "name": "Bun Maska", "price": null, "vegetarian": true}]}""").status())
                .isEqualTo(400);
        assertThat(owner.post("/api/staff/owner/menu/import", """
                {"items": [{"section": "Snacks", "name": "Bun Maska", "price": 50, "vegetarian": null}]}""").status())
                .isEqualTo(400);
        assertThat(db.queryForObject("select count(*) from dish where name = 'Bun Maska'", Integer.class)).isZero();
    }

    @Test
    void whenTheAiIsOffTheOwnerIsToldToAddDishesByHand() {
        model.ready = false;
        HttpResponse<byte[]> reply = owner.sendBytes("POST", "/api/staff/owner/menu/read", "image/jpeg", JPEG);
        assertThat(reply.statusCode()).isEqualTo(503);
        assertThat(new String(reply.body())).contains("add dishes by hand");
        model.ready = true;
        model.pictureAnswer = "I can't see a menu here.";
        assertThat(owner.sendBytes("POST", "/api/staff/owner/menu/read", "image/jpeg", JPEG).statusCode()).isEqualTo(400);
    }

    @Test
    void onlyTheOwnerCanReadOrImport() {
        Client staff = signedIn("staff", "2222");
        assertThat(staff.sendBytes("POST", "/api/staff/owner/menu/read", "image/jpeg", JPEG).statusCode()).isEqualTo(403);
        assertThat(staff.post("/api/staff/owner/menu/import", "{\"items\": []}").status()).isEqualTo(403);
    }
}
