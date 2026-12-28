package ai.swaadh.waiter;

import ai.swaadh.common.Tenant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

import ai.swaadh.ai.ChatModel.Tool;
import ai.swaadh.ai.ChatModel.ToolCall;
import ai.swaadh.assistance.AssistanceService;
import ai.swaadh.common.Problem;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.Preference;
import ai.swaadh.model.ServiceRequest;
import ai.swaadh.ordering.CartService;
import ai.swaadh.ordering.ChangeService;
import ai.swaadh.ordering.Visit;
import ai.swaadh.ordering.ReturnService;
import ai.swaadh.feedback.FeedbackService;
import ai.swaadh.model.ReturnRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The only things the AI waiter can do. Each one goes through the same rules as a guest tapping the screen,
 * for this guest's table only. None of them can place an order, set a price or give money back.
 */
@Component
class WaiterTools {
    /** What a tool returns to the model, and a sentence for the guest if it changed something. */
    record Result(String forModel, String action) {}

    private final CartService cart;
    private final ChangeService changes;
    private final AssistanceService assistance;
    private final ReturnService returns;
    private final FeedbackService feedback;
    private final DishRepository dishes;
    private final TableSnapshot snapshot;
    private final JsonMapper json;

    WaiterTools(CartService cart, ChangeService changes, AssistanceService assistance, ReturnService returns,
            FeedbackService feedback, DishRepository dishes,
            TableSnapshot snapshot, JsonMapper json) {
        this.cart = cart;
        this.changes = changes;
        this.assistance = assistance;
        this.returns = returns;
        this.feedback = feedback;
        this.dishes = dishes;
        this.snapshot = snapshot;
        this.json = json;
    }

    static final List<Tool> TOOLS = List.of(
            new Tool("add_to_cart", "Add a dish to the table's shared cart. Only when the guest clearly asks for it. "
                    + "This does not send anything to the kitchen.", schema(Map.of(
                            "dish_id", prop("integer", "The dish id from the menu"),
                            "quantity", prop("integer", "How many, 1 to 20"),
                            "preferences", Map.of("type", "array", "description", "Quick preferences, if the dish offers them",
                                    "items", Map.of("type", "string", "enum", names())),
                            "note", prop("string", "Any other wish for the kitchen, in a few words")), "dish_id")),
            new Tool("update_cart_item", "Change the quantity of a line in the cart. Quantity 0 removes it.",
                    schema(Map.of("cart_line_id", prop("integer", "The cart line id"),
                            "quantity", prop("integer", "New quantity, 0 to remove")), "cart_line_id", "quantity")),
            new Tool("get_table_status", "Read this table's cart, orders, cooking times and bill as they are right now.",
                    schema(Map.of())),
            new Tool("read_menu", "Read which dishes are available or sold out right now.", schema(Map.of())),
            new Tool("call_staff", "Ask a member of staff to come to the table. Use it for allergies, payment, "
                    + "or anything you can't do.",
                    schema(Map.of("reason", prop("string", "Why, in a few words")), "reason")),
            new Tool("change_ordered_dish", "Change or cancel a dish that was already ordered. Before cooking (NEW) "
                    + "anything can change at once and quantity can only go down. Once COOKING or READY it can NOT be "
                    + "cancelled or made fewer: the guest can only add a preference or add to the note (keep the old "
                    + "note and add after it), and the kitchen decides.",
                    schema(Map.of("order_item_id", prop("integer", "The ordered dish id from get_table_status"),
                            "cancel", prop("boolean", "True to cancel the dish"),
                            "quantity", prop("integer", "New, lower quantity"),
                            "preferences", Map.of("type", "array", "items", Map.of("type", "string", "enum", names())),
                            "note", prop("string", "New note for the kitchen")), "order_item_id")),
            new Tool("request_return", "For a dish that has been SERVED and has a problem: ask staff to take it off "
                    + "the bill (RETURN), cook it again (REMAKE) or swap it for another dish (EXCHANGE). Staff decide; "
                    + "nothing is refunded or remade until they approve.",
                    schema(Map.of("order_item_id", prop("integer", "The served dish's order_item_id"),
                            "kind", Map.of("type", "string", "enum", List.of("RETURN", "REMAKE", "EXCHANGE")),
                            "quantity", prop("integer", "How many of that dish, default all"),
                            "exchange_dish_id", prop("integer", "For EXCHANGE: the dish id the guest wants instead"),
                            "reason", prop("string", "What was wrong, in the guest's words")),
                            "order_item_id", "kind", "reason")),
            new Tool("file_complaint", "Record a complaint for the manager, about service, waiting, cleanliness or "
                    + "anything else. Staff reply in the app.",
                    schema(Map.of("text", prop("string", "The complaint, in the guest's words")), "text")));

    Result run(Visit visit, ToolCall call) {
        try {
            return switch (call.name()) {
                case "add_to_cart" -> add(visit, call.arguments());
                case "update_cart_item" -> updateCart(visit, call.arguments());
                case "get_table_status" -> new Result(snapshot.status(visit), null);
                case "read_menu" -> new Result(snapshot.availability(), null);
                case "call_staff" -> callStaff(visit, call.arguments());
                case "change_ordered_dish" -> changeOrdered(visit, call.arguments());
                case "request_return" -> requestReturn(visit, call.arguments());
                case "file_complaint" -> fileComplaint(visit, call.arguments());
                default -> error("There is no tool called " + call.name() + ".");
            };
        } catch (Problem problem) {
            return error(problem.getMessage());
        } catch (RuntimeException e) {
            return error("That didn't work. Check the ids and try again.");
        }
    }

    private Result add(Visit visit, JsonNode args) {
        Dish dish = findDish(args.path("dish_id"));
        if (dish == null) {
            return error("That dish isn't on the menu. Use a dish_id from the menu.");
        }
        int quantity = args.path("quantity").asInt(1);
        List<Preference> offered = new ArrayList<>();
        List<String> other = new ArrayList<>();
        for (JsonNode p : args.path("preferences")) {
            Preference preference = preference(p.asString());
            if (preference != null && dish.preferences.contains(preference)) {
                offered.add(preference);
            } else {
                other.add(p.asString().replace('_', ' ').toLowerCase(Locale.ROOT));
            }
        }
        // Wishes the dish has no button for go to the kitchen as a note instead.
        String note = String.join(", ", concat(other, args.path("note").asString("").strip()));
        cart.add(visit, dish.id, quantity, offered, note);
        String extra = String.join(", ", concat(offered.stream().map(WaiterTools::label).toList(), note));
        String action = "Added " + quantity + " × " + dish.name + (extra.isEmpty() ? "" : " (" + extra + ")") + " to the cart";
        return new Result(ok(action + ". The guest must still tap Place order."), action);
    }

    private Result updateCart(Visit visit, JsonNode args) {
        long line = args.path("cart_line_id").asLong(-1);
        int quantity = args.path("quantity").asInt(-1);
        String name = snapshot.cartLineName(visit, line);
        if (name == null) {
            return error("There is no cart line " + line + ". Use get_table_status to see the cart.");
        }
        if (quantity == 0) {
            cart.remove(visit, line);
            return new Result(ok("Removed " + name + " from the cart."), "Removed " + name + " from the cart");
        }
        cart.setQuantity(visit, line, quantity);
        return new Result(ok("Set " + name + " to " + quantity + "."), "Changed " + name + " to " + quantity + " in the cart");
    }

    private Result callStaff(Visit visit, JsonNode args) {
        String reason = args.path("reason").asString("").strip();
        assistance.ask(visit, ServiceRequest.Kind.CALL_STAFF, reason.isEmpty() ? "Asked by the AI waiter" : "AI waiter: " + reason);
        return new Result(ok("A member of staff has been asked to come."), "Asked a member of staff to come to your table");
    }

    private Result requestReturn(Visit visit, JsonNode args) {
        long item = args.path("order_item_id").asLong(-1);
        TableSnapshot.Ordered ordered = snapshot.orderedItem(visit, item);
        if (ordered == null) {
            return error("There is no ordered dish " + item + " at this table. Use get_table_status.");
        }
        ReturnRequest.Kind kind;
        try {
            kind = ReturnRequest.Kind.valueOf(args.path("kind").asString("").strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return error("kind must be RETURN, REMAKE or EXCHANGE.");
        }
        Long exchange = null;
        if (kind == ReturnRequest.Kind.EXCHANGE) {
            Dish other = findDish(args.path("exchange_dish_id"));
            if (other == null) {
                return error("Ask the guest which dish they want instead, then give its exchange_dish_id.");
            }
            exchange = other.id;
        }
        if (!args.hasNonNull("quantity") && ordered.quantity() > 1) {
            return error("The table has " + ordered.quantity() + " × " + ordered.name() + ". Ask the guest how many "
                    + "had the problem, then call request_return again with quantity.");
        }
        int quantity = args.path("quantity").asInt(ordered.quantity());
        returns.ask(visit, item, kind, quantity, exchange, args.path("reason").asString(""));
        String what = switch (kind) {
            case RETURN -> "take " + ordered.name() + " off the bill";
            case REMAKE -> "remake " + ordered.name();
            case EXCHANGE -> "exchange " + ordered.name();
        };
        return new Result(ok("Asked staff to " + what + ". Staff will decide; nothing has been approved yet."),
                "Asked staff to " + what);
    }

    private Result fileComplaint(Visit visit, JsonNode args) {
        feedback.complain(visit, args.path("text").asString(""));
        return new Result(ok("The complaint has been sent to the staff. They will reply in the app."),
                "Sent your complaint to the staff");
    }

    private Result changeOrdered(Visit visit, JsonNode args) {
        long item = args.path("order_item_id").asLong(-1);
        TableSnapshot.Ordered ordered = snapshot.orderedItem(visit, item);
        if (ordered == null) {
            return error("There is no ordered dish " + item + " at this table. Use get_table_status.");
        }
        ChangeService.Outcome outcome;
        String what;
        if (args.path("cancel").asBoolean(false)) {
            outcome = changes.cancel(visit, item);
            what = "cancel " + ordered.name();
        } else {
            int quantity = args.path("quantity").asInt(ordered.quantity());
            List<Preference> preferences = args.has("preferences")
                    ? toPreferences(args.path("preferences")) : ordered.preferences();
            String note = args.has("note") ? args.path("note").asString("") : ordered.note();
            // Once cooking, a model often sends only the new words; keep what was already asked for.
            if (ordered.cooking() && !ordered.note().isBlank() && !note.startsWith(ordered.note())) {
                note = ordered.note() + ", " + note;
            }
            outcome = changes.change(visit, item, quantity, preferences, note);
            what = "change " + ordered.name();
        }
        String action = outcome == ChangeService.Outcome.DONE
                ? capitalise(what.replaceFirst("^cancel", "cancelled").replaceFirst("^change", "changed"))
                : "Asked the kitchen to " + what;
        return new Result(ok(action + (outcome == ChangeService.Outcome.DONE ? "." : ". The kitchen will decide.")), action);
    }

    /** Accepts an id, or the dish name if the model sent that instead. */
    private Dish findDish(JsonNode value) {
        if (value.canConvertToLong() || value.asString("").matches("\\d+")) {
            return dishes.findById(value.asLong()).filter(d -> d.restaurantId == Tenant.id()).orElse(null);
        }
        String name = value.asString("").strip().toLowerCase(Locale.ROOT);
        if (name.isEmpty()) {
            return null;
        }
        List<Dish> all = dishes.findByRestaurantId(Tenant.id());
        List<Dish> exact = all.stream().filter(d -> d.name.toLowerCase(Locale.ROOT).equals(name)).toList();
        if (exact.size() == 1) {
            return exact.get(0);
        }
        List<Dish> partial = all.stream().filter(d -> d.name.toLowerCase(Locale.ROOT).contains(name)).toList();
        return partial.size() == 1 ? partial.get(0) : null;
    }

    private static List<Preference> toPreferences(JsonNode list) {
        List<Preference> out = new ArrayList<>();
        for (JsonNode p : list) {
            Preference preference = preference(p.asString());
            if (preference != null) {
                out.add(preference);
            }
        }
        return out;
    }

    private static Preference preference(String text) {
        try {
            return Preference.valueOf(text.strip().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String label(Preference p) {
        return capitalise(p.name().replace('_', ' ').toLowerCase(Locale.ROOT));
    }

    private static String capitalise(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static List<String> concat(List<String> list, String extra) {
        List<String> out = new ArrayList<>(list);
        if (!extra.isEmpty()) {
            out.add(extra);
        }
        return out;
    }

    private String ok(String message) {
        return json.writeValueAsString(Map.of("ok", true, "result", message));
    }

    private Result error(String message) {
        return new Result(json.writeValueAsString(Map.of("ok", false, "error", message)), null);
    }

    private static List<String> names() {
        return java.util.Arrays.stream(Preference.values()).map(Enum::name).toList();
    }

    private static Map<String, Object> prop(String type, String description) {
        return Map.of("type", type, "description", description);
    }

    private static Map<String, Object> schema(Map<String, Object> properties, String... required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.of(required));
        return schema;
    }
}
