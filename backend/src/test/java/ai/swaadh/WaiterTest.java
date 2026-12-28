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
                "SOLD OUT", "read_back_order", "in their NEXT message", "THIS TABLE NOW", "CART");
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
        assertThat(ask("ok send it").body().get("reply").asString()).contains("hasn't gone to the kitchen yet");
        assertThat(count("customer_order")).isZero();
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

    long cartLine() {
        return guest.state().get("cart").get("lines").get(0).get("id").asLong();
    }

    /** Asks how the guest wants it, reads the order back, and sends it only after a yes in a later message. */
    @Test
    void theWaiterTakesTheOrderAndSendsItOnlyAfterTheGuestSaysYes() {
        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 1}".formatted(dish("Butter Chicken")));
        says("Lovely choice. Would you like it less spicy? Anything else for the chef?");
        Reply first = ask("one butter chicken please");
        assertThat(lastToolResult()).contains("ask about");
        assertThat(first.body().get("confirm").isNull()).isTrue();

        calls("update_cart_item", "{\"cart_line_id\": %d, \"preferences\": [\"LESS_SPICY\"], \"note\": \"extra gravy\"}".formatted(cartLine()));
        says("Done, less spicy with extra gravy.");
        assertThat(ask("less spicy and extra gravy").body().get("actions").get(0).asString())
                .isEqualTo("Updated Butter Chicken in the cart: Less spicy, extra gravy");

        calls("read_back_order", "{}");
        calls("send_order", "{}");
        says("One Butter Chicken, less spicy, extra gravy. Shall I send this to the kitchen?");
        Reply readBack = ask("that's all");
        assertThat(lastToolResult()).contains("Wait for the guest to say yes");
        assertThat(count("customer_order")).isZero();
        assertThat(readBack.body().get("confirm").get("totalPaise").asLong())
                .isEqualTo(guest.state().get("cart").get("bill").get("totalPaise").asLong());

        calls("send_order", "{}");
        says("It's with the kitchen now.");
        Reply yes = ask("yes please");
        assertThat(yes.body().get("actions").get(0).asString()).startsWith("Sent your order to the kitchen");
        assertThat(yes.body().get("confirm").isNull()).isTrue();
        assertThat(count("customer_order")).isEqualTo(1);
        JsonNode item = guest.state().get("orders").get(0).get("items").get(0);
        assertThat(item.get("preferences").get(0).asString()).isEqualTo("LESS_SPICY");
        assertThat(item.get("note").asString()).isEqualTo("extra gravy");
        assertThat(guest.state().get("cart").get("lines").size()).isZero();
    }

    @Test
    void theWaiterCannotSendWithoutReadingBackOrWhenTheGuestHoldsBack() {
        guest.add("Garlic Naan", 2);
        calls("send_order", "{}");
        says("Please check your order first.");
        ask("send it");
        assertThat(lastToolResult()).contains("Not sent");

        calls("read_back_order", "{}");
        says("Two Garlic Naan. Shall I send it?");
        ask("that's it");
        calls("send_order", "{}");
        says("No problem, take your time.");
        ask("no wait, not yet");
        assertThat(lastToolResult()).contains("hasn't said yes");
        calls("send_order", "{}");
        says("Okay.");
        ask("रुको अभी नहीं");
        assertThat(lastToolResult()).contains("hasn't said yes");
        assertThat(count("customer_order")).isZero();
    }

    @Test
    void aCartChangedAfterTheReadBackIsNotSent() {
        guest.add("Garlic Naan", 2);
        calls("read_back_order", "{}");
        says("Two Garlic Naan. Shall I send it?");
        ask("done");
        new GuestPhone(1).join().add("Mango Lassi", 1);
        calls("send_order", "{}");
        says("Let me check again.");
        ask("yes");
        assertThat(lastToolResult()).contains("The cart changed");
        assertThat(count("customer_order")).isZero();
    }

    @Test
    void sayingHowADishIsMadeChangesItInsteadOfAddingAnother() {
        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 1}".formatted(dish("Butter Chicken")));
        says("Added.");
        ask("butter chicken");
        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 1, \"preferences\": [\"LESS_SPICY\"], \"note\": \"Please make it less spicy as requested. Extra gravy.\"}".formatted(dish("Butter Chicken")));
        calls("update_cart_item", "{\"cart_line_id\": %d, \"preferences\": [\"LESS_SPICY\"], \"note\": \"Please make it less spicy as requested. Extra gravy.\"}".formatted(cartLine()));
        says("**Done**, less spicy with extra gravy.");
        Reply reply = ask("less spicy, extra gravy");
        JsonNode lines = guest.state().get("cart").get("lines");
        assertThat(lines.size()).isEqualTo(1);
        assertThat(lines.get(0).get("quantity").asInt()).isEqualTo(1);
        assertThat(lines.get(0).get("note").asString()).isEqualTo("Extra gravy");
        assertThat(reply.body().get("reply").asString()).isEqualTo("Done, less spicy with extra gravy.");

        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 1, \"another_one\": true}".formatted(dish("Butter Chicken")));
        says("Added another one, made the usual way.");
        ask("and one more butter chicken, normal");
        assertThat(guest.state().get("cart").get("lines").size()).isEqualTo(2);
    }

    @Test
    void oneDishsWishesAreNotCopiedOntoAnother() {
        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 2, \"preferences\": [\"LESS_SPICY\"], \"note\": \"less spicy, extra gravy\"}".formatted(dish("Garlic Naan")));
        says("Added two garlic naan.");
        ask("and two garlic naan");
        JsonNode line = guest.state().get("cart").get("lines").get(0);
        assertThat(line.get("preferences").size()).isZero();
        assertThat(line.get("note").asString()).isEmpty();

        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 1, \"note\": \"extra butter on top\"}".formatted(dish("Tandoori Roti")));
        says("Added.");
        ask("one tandoori roti with butter on top");
        assertThat(guest.state().get("cart").get("lines").get(1).get("note").asString()).isEqualTo("extra butter on top");
    }

    @Test
    void optionsTheGuestDidntAskForInHindiAreLeftOff() {
        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 1, \"preferences\": [\"NO_ICE\"]}".formatted(dish("Mango Lassi")));
        calls("add_to_cart", "{\"dish_id\": %d, \"quantity\": 1, \"preferences\": [\"LESS_SPICY\"]}".formatted(dish("Paneer Tikka")));
        says("ठीक है।");
        ask("एक मैंगो लस्सी और एक पनीर टिक्का कम तीखा");
        JsonNode lines = guest.state().get("cart").get("lines");
        assertThat(lines.get(0).get("preferences").size()).as("no ice was never asked for").isZero();
        assertThat(lines.get(1).get("preferences").get(0).asString()).isEqualTo("LESS_SPICY");
    }

    @Test
    void aReadBackInTheWaitersOwnWordsWithTheRightTotalCanBeConfirmed() {
        guest.add("Garlic Naan", 2);
        long total = guest.state().get("cart").get("bill").get("totalPaise").asLong();
        says("Two Garlic Naan, total ₹%d. Shall I send it?".formatted(total / 100));
        Reply readBack = ask("that's all");
        assertThat(readBack.body().get("confirm").get("lines").get(0).asString()).startsWith("2 × Garlic Naan");
        calls("send_order", "{}");
        says("Sent.");
        ask("yes");
        assertThat(count("customer_order")).isEqualTo(1);
    }

    @Test
    void sendingWithoutAReadBackReadsItBackSoTheNextYesWorks() {
        guest.add("Garlic Naan", 2);
        calls("send_order", "{}");
        says("Two Garlic Naan. Shall I send it?");
        Reply first = ask("send it");
        assertThat(lastToolResult()).contains("Not sent", "Garlic Naan");
        assertThat(count("customer_order")).isZero();
        assertThat(first.body().get("confirm").isNull()).isFalse();
        calls("send_order", "{}");
        says("Sent.");
        ask("yes");
        assertThat(count("customer_order")).isEqualTo(1);
    }
}
