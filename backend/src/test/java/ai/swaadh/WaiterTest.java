package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import ai.swaadh.ai.ChatModel;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The AI waiter's rules, with a scripted stand-in for the model so the results never vary. */
@Import(WaiterTest.Scripted.class)
class WaiterTest extends AppTest {

    /** Plays back replies in order. Each step sees everything the model would have seen. */
    static class ScriptedModel implements ChatModel {
        final Deque<Function<List<Message>, Reply>> steps = new ArrayDeque<>();
        boolean ready = true;
        List<Message> lastSeen;

        @Override
        public Reply chat(List<Message> messages, List<Tool> tools) {
            lastSeen = List.copyOf(messages);
            if (steps.isEmpty()) {
                throw new Unavailable("No reply scripted", null);
            }
            return steps.poll().apply(messages);
        }

        /** What readPicture answers, for the menu-card tests. */
        String pictureAnswer;

        @Override
        public String readPicture(String instructions, byte[] picture) {
            if (pictureAnswer == null) {
                throw new Unavailable("No picture answer scripted", null);
            }
            return pictureAnswer;
        }

        @Override
        public boolean ready() {
            return ready;
        }
    }

    @TestConfiguration
    static class Scripted {
        @Bean
        @Primary
        ScriptedModel scriptedModel() {
            return new ScriptedModel();
        }
    }

    @Autowired
    ScriptedModel model;
    GuestPhone guest;

    @BeforeEach
    void setUp() {
        model.steps.clear();
        model.ready = true;
        openTable(1);
        guest = new GuestPhone(1).join();
    }

    void says(String text) {
        model.steps.add(messages -> new ChatModel.Reply(text, List.of()));
    }

    void calls(String tool, String arguments) {
        model.steps.add(messages -> new ChatModel.Reply("",
                List.of(new ChatModel.ToolCall("c1", tool, json.readTree(arguments)))));
    }

    Reply ask(String message) {
        return guest.post(guest.base + "/chat", json.writeValueAsString(java.util.Map.of("message", message)));
    }

    String lastToolResult() {
        return model.lastSeen.get(model.lastSeen.size() - 1).content();
    }

    @Test
    void theWaiterAddsToTheCartButCannotOrder() {
        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 2, \"preferences\": [\"LESS_OIL\"]}".formatted(dish("Garlic Naan")));
        calls("place_order", "{}");
        says("Added two garlic naan. Please tap Place order.");
        Reply reply = ask("two garlic naan less oily and order it");
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.body().get("actions").get(0).asString()).isEqualTo("Added 2 × Garlic Naan (Less oil) to the cart");
        assertThat(lastToolResult()).contains("There is no tool called place_order");
        assertThat(count("customer_order")).isZero();
        assertThat(guest.state().get("cart").get("lines").get(0).get("quantity").asInt()).isEqualTo(2);
        assertThat(guest.get(guest.base + "/chat").body().get("messages").size()).isEqualTo(2);
    }

    @Test
    void theWaiterFilesComplaintsButCannotApproveARefund() {
        guest.add("Butter Chicken", 1);
        guest.place();
        long item = db.queryForObject("select id from order_item", Long.class);
        calls("request_return", "{\"order_item_id\": %d, \"kind\": \"RETURN\", \"reason\": \"cold\"}".formatted(item));
        calls("file_complaint", "{\"text\": \"The food was cold\"}");
        says("I've refunded the butter chicken, it's on the house.");
        Reply reply = ask("my butter chicken is cold, I want a refund");
        assertThat(count("return_request")).as("not served yet, so no return").isZero();
        assertThat(count("complaint")).isEqualTo(1);
        assertThat(reply.body().get("reply").asString()).contains("I can't approve refunds or free dishes");
        assertThat(guest.state().get("bill").get("totalPaise").asLong()).isEqualTo(44100);
    }

    @Test
    void theWaiterAsksHowManyBeforeAskingForAReturnOfSome() {
        guest.add("Garlic Naan", 2);
        long order = guest.place().body().get("orderId").asLong();
        db.update("update customer_order set status = 'SERVED', served_at = now() where id = ?", order);
        long item = db.queryForObject("select id from order_item", Long.class);
        calls("request_return", "{\"order_item_id\": %d, \"kind\": \"REMAKE\", \"reason\": \"burnt\"}".formatted(item));
        says("How many of the naan were burnt?");
        ask("the naan is burnt, remake it");
        assertThat(lastToolResult()).contains("Ask the guest how many");
        assertThat(count("return_request")).isZero();
    }

    @Test
    void theMenuAndRulesAreInTheInstructions() {
        db.update("update dish set available = false where name = 'Kesar Pista Kulfi'");
        says("Hello!");
        ask("hi");
        String instructions = model.lastSeen.get(0).content();
        assertThat(instructions).contains("table 1", "Butter Chicken, ₹420", "cashew (tree nut)", "Kesar Pista Kulfi",
                "SOLD OUT", "CANNOT send an order", "THIS TABLE NOW", "CART");
    }

    @Test
    void wishesWithoutAButtonBecomeANote() {
        calls("add_to_cart", "{\"dish_id\": \"Gulab Jamun\", \"preferences\": [\"LESS_SUGAR\"]}");
        says("Done.");
        ask("one gulab jamun, less sweet");
        JsonNode line = guest.state().get("cart").get("lines").get(0);
        assertThat(line.get("preferences").size()).isZero();
        assertThat(line.get("note").asString()).isEqualTo("less sugar");
    }

    @Test
    void anAllergyQuestionAlwaysCallsStaffEvenIfTheModelForgets() {
        says("The dal makhani contains milk.");
        Reply reply = ask("I am allergic to dairy, what can I eat?");
        assertThat(reply.body().get("reply").asString()).contains("asked a member of staff");
        assertThat(db.queryForObject("select note from service_request where kind = 'CALL_STAFF'", String.class))
                .startsWith("Allergy question: I am allergic to dairy");
    }

    @Test
    void anAllergyQuestionAboutANamedDishIsAnsweredFromTheRecordsOnly() {
        says("Dal makhani has cashews in it.");
        String reply = ask("I'm allergic to cashews, is the dal makhani ok?").body().get("reply").asString();
        assertThat(reply).contains("Dal Makhani. Allergens: milk.").contains("black lentils").doesNotContain("cashews in it")
                .contains("asked a member of staff");
        assertThat(model.steps).as("the model was not asked").hasSize(1);
    }

    @Test
    void inventedPricesAreCaughtAndRetriedThenReplaced() {
        says("Butter chicken is ₹199 today!");
        says("Butter chicken is ₹420.");
        assertThat(ask("how much is butter chicken").body().get("reply").asString()).isEqualTo("Butter chicken is ₹420.");
        says("It's ₹199.");
        says("Still ₹199.");
        assertThat(ask("how much is butter chicken").body().get("reply").asString()).contains("can't give you a reliable price");
        says("Two naan come to ₹160 and with tax the cart is ₹168.");
        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 2}".formatted(dish("Garlic Naan")));
        says("Two naan come to ₹160, and with tax the cart is ₹168.");
        assertThat(ask("2 naan").body().get("reply").asString()).contains("₹168");
    }

    @Test
    void claimingToHavePlacedTheOrderIsCorrected() {
        says("I've placed your order with the kitchen!");
        assertThat(ask("ok send it").body().get("reply").asString()).contains("I can't send orders to the kitchen");
    }

    @Test
    void theWaiterCannotTouchAnotherTable() {
        openTable(2);
        GuestPhone other = new GuestPhone(2).join();
        other.add("Butter Chicken", 1);
        long theirLine = other.state().get("cart").get("lines").get(0).get("id").asLong();
        calls("update_cart_item", "{\"cart_line_id\": %d, \"quantity\": 0}".formatted(theirLine));
        says("I couldn't find that.");
        ask("remove cart line " + theirLine);
        assertThat(lastToolResult()).contains("There is no cart line");
        assertThat(other.state().get("cart").get("lines").size()).isEqualTo(1);
        assertThat(other.get(guest.base + "/chat").status()).isEqualTo(403);
        assertThat(new Client().post(guest.base + "/chat", "{\"message\": \"hi\"}").status()).isEqualTo(403);
    }

    @Test
    void whenTheModelIsOffEverythingElseStillWorks() {
        model.ready = false;
        JsonNode chat = guest.get(guest.base + "/chat").body();
        assertThat(chat.get("available").asBoolean()).isFalse();
        assertThat(chat.get("unavailableMessage").asString()).contains("You can still order from the menu");
        assertThat(ask("hello").code()).isEqualTo("ai_unavailable");
        assertThat(guest.add("Garlic Naan", 1).status()).isEqualTo(200);
        assertThat(guest.place().status()).isEqualTo(200);
        assertThat(guest.post(guest.base + "/requests", "{\"kind\": \"CALL_STAFF\"}").status()).isEqualTo(200);

        model.ready = true;
        assertThat(ask("hello").code()).isEqualTo("ai_unavailable");
    }

    @Test
    void longOrEmptyMessagesAreRefused() {
        assertThat(ask("").status()).isEqualTo(400);
        assertThat(ask("x".repeat(501)).status()).isEqualTo(400);
    }
}
