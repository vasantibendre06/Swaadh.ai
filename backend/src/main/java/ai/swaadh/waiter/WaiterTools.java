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
 * for this guest's table only. None of them can set a price or give money back. An order reaches the kitchen
 * only after the waiter has read the whole cart back (as the server sees it) and the guest has agreed in a
 * later message, with the cart unchanged since.
 */
@Component
class WaiterTools {
    /** What a tool returns to the model, and a sentence for the guest if it changed something. */
    record Result(String forModel, String action) {}

    /** One guest message being answered: when it arrived and what it said. */
    record Turn(java.time.Instant started, String message) {}

    /** The cart as it was read back to a guest, waiting for their yes. */
    record ReadBack(long sessionId, long version, long totalPaise, java.time.Instant at, List<String> lines) {}

    /** A read-back expires, so an old "shall I send it?" can't be answered much later. */
    static final java.time.Duration READ_BACK_LASTS = java.time.Duration.ofMinutes(10);

    private final java.util.concurrent.ConcurrentHashMap<Long, ReadBack> readBacks = new java.util.concurrent.ConcurrentHashMap<>();
    private final ai.swaadh.ordering.OrderService orders;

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
            TableSnapshot snapshot, JsonMapper json, ai.swaadh.ordering.OrderService orders) {
        this.orders = orders;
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
                            "note", prop("string", "Only a wish for THIS dish that the preferences don't cover, in a few "
                                    + "words, for example 'extra gravy'. Leave it empty if there is none."),
                            "another_one", prop("boolean", "True only if the dish is already in the cart and the guest "
                                    + "wants one MORE, made differently")), "dish_id")),
            new Tool("update_cart_item", "Change a dish in the cart: its quantity (0 removes it), and/or how it is "
                    + "made. Give preferences and note only to change them; they replace the old ones, so include "
                    + "anything the guest asked for before that still applies.",
                    schema(Map.of("cart_line_id", prop("integer", "The cart line id"),
                            "quantity", prop("integer", "New quantity, 0 to remove"),
                            "preferences", Map.of("type", "array", "description", "The full list of quick preferences",
                                    "items", Map.of("type", "string", "enum", names())),
                            "note", prop("string", "The full note for the kitchen, for example 'extra gravy, no coriander'")),
                            "cart_line_id")),
            new Tool("read_back_order", "When the guest has finished choosing: get the cart exactly as it would go "
                    + "to the kitchen, with every change and the total. Read it back to the guest and ask if you "
                    + "should send it. Never send in the same reply.", schema(Map.of())),
            new Tool("send_order", "Send the cart to the kitchen. Only after you read the order back with "
                    + "read_back_order in an earlier reply AND the guest has now clearly said yes.", schema(Map.of())),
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
        return run(visit, call, new Turn(java.time.Instant.now(), ""));
    }

    Result run(Visit visit, ToolCall call, Turn turn) {
        try {
            return switch (call.name()) {
                case "read_back_order" -> readBack(visit);
                case "add_to_cart" -> add(visit, call.arguments(), turn);
                case "update_cart_item" -> updateCart(visit, call.arguments(), turn);
                case "send_order" -> send(visit, turn);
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

    private Result add(Visit visit, JsonNode args, Turn turn) {
        Dish dish = findDish(args.path("dish_id"));
        if (dish == null) {
            return error("That dish isn't on the menu. Use a dish_id from the menu.");
        }
        int quantity = args.path("quantity").asInt(1);
        // A small model often "adds" a dish again when the guest only says how they want it.
        Long already = snapshot.cartLineFor(visit, dish.id);
        if (already != null && !args.path("another_one").asBoolean(false)) {
            return error(dish.name + " is already in the cart as cart_line_id " + already + ". To change how it's made "
                    + "or how many, use update_cart_item on that line. Only if the guest clearly wants another one, "
                    + "made differently, call add_to_cart again with another_one true.");
        }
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
        // Only what the guest asked for in this message, so one dish's wishes can't be copied onto another.
        offered.removeIf(p -> !Guards.asked(turn.message(), p));
        other.removeIf(o -> preference(o) != null && !Guards.asked(turn.message(), preference(o)));
        String note = tidyNote(String.join(", ", concat(other,
                Guards.askedParts(turn.message(), args.path("note").asString("").strip(), ""))), offered);
        cart.add(visit, dish.id, quantity, offered, note);
        String extra = String.join(", ", concat(offered.stream().map(WaiterTools::label).toList(), note));
        String action = "Added " + quantity + " × " + dish.name + (extra.isEmpty() ? "" : " (" + extra + ")") + " to the cart";
        return new Result(ok(action + "." + (dish.preferences.isEmpty() ? ""
                : " If the guest didn't say how they want it, ask about: " + String.join(", ",
                        dish.preferences.stream().map(WaiterTools::label).toList()) + ".")), action);
    }

    private Result updateCart(Visit visit, JsonNode args, Turn turn) {
        long line = args.path("cart_line_id").asLong(-1);
        String name = snapshot.cartLineName(visit, line);
        if (name == null) {
            return error("There is no cart line " + line + ". Use get_table_status to see the cart.");
        }
        boolean customising = args.has("preferences") || args.has("note");
        if (!args.has("quantity") && !customising) {
            return error("Give a quantity, or the preferences and note to change.");
        }
        if (args.has("quantity") && args.path("quantity").asInt(-1) == 0) {
            cart.remove(visit, line);
            return new Result(ok("Removed " + name + " from the cart."), "Removed " + name + " from the cart");
        }
        List<String> done = new ArrayList<>();
        if (args.has("quantity")) {
            int quantity = args.path("quantity").asInt(-1);
            cart.setQuantity(visit, line, quantity);
            done.add(quantity + " of them");
        }
        if (customising) {
            Dish dish = dishes.findById(snapshot.cartLineDishId(visit, line)).orElseThrow();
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
            // Only what the guest asks for now, or had already asked for on this dish.
            TableSnapshot.LineNow before = snapshot.lineNow(visit, line);
            offered.removeIf(p -> !before.preferences().contains(p) && !Guards.asked(turn.message(), p));
            other.removeIf(o -> preference(o) != null && !before.note().toLowerCase(Locale.ROOT).contains(o)
                    && !Guards.asked(turn.message(), preference(o)));
            String note = tidyNote(String.join(", ", concat(other,
                    Guards.askedParts(turn.message(), args.path("note").asString("").strip(), before.note()))), offered);
            cart.customise(visit, line, offered, note);
            String how = String.join(", ", concat(offered.stream().map(WaiterTools::label).toList(), note));
            done.add(how.isEmpty() ? "made the usual way" : how);
        }
        String action = "Updated " + name + " in the cart: " + String.join(", ", done);
        return new Result(ok(action + "."), action);
    }

    /** Remembers the cart as it is now as read back to the guest. Empty if there is nothing that could be sent. */
    java.util.Optional<TableSnapshot.CartSummary> remember(Visit visit) {
        TableSnapshot.CartSummary summary = snapshot.cartSummary(visit);
        if (summary.lines() == 0 || !summary.soldOut().isEmpty()) {
            return java.util.Optional.empty();
        }
        readBacks.put(visit.guestId(), new ReadBack(visit.sessionId(), summary.version(), summary.totalPaise(),
                java.time.Instant.now(), List.of(summary.text().strip().split("\n"))));
        return java.util.Optional.of(summary);
    }

    private Result readBack(Visit visit) {
        TableSnapshot.CartSummary summary = snapshot.cartSummary(visit);
        if (summary.lines() == 0) {
            return error("The cart is empty. Ask the guest what they would like first.");
        }
        if (!summary.soldOut().isEmpty()) {
            return error("Sold out: " + summary.soldOut() + ". Tell the guest and remove it from the cart before reading back.");
        }
        remember(visit);
        return new Result(json.writeValueAsString(Map.of("ok", true,
                "order", summary.text().strip(),
                "total_with_tax", TableSnapshot.rupees(summary.totalPaise()),
                "next", "Read this back to the guest with every change and the total, then ask if you should send it "
                        + "to the kitchen. Wait for their answer; don't call send_order now.")), null);
    }

    private Result send(Visit visit, Turn turn) {
        ReadBack read = readBacks.get(visit.guestId());
        if (read == null || read.sessionId() != visit.sessionId()
                || read.at().isBefore(turn.started().minus(READ_BACK_LASTS))) {
            // Nothing was read back: do it now, so the guest's next yes can send exactly this.
            return remember(visit).map(summary -> error("Not sent: the guest hasn't confirmed this order yet. Read it "
                    + "back now and ask if you should send it: " + summary.text().strip().replace("\n", "; ")
                    + ". Total with tax " + TableSnapshot.rupees(summary.totalPaise()) + "."))
                    .orElseGet(() -> error("The cart is empty or has a sold out dish. Check it with get_table_status."));
        }
        if (!read.at().isBefore(turn.started())) {
            return error("You just read the order back. Wait for the guest to say yes before sending it.");
        }
        if (Guards.holdsBack(turn.message())) {
            return error("The guest hasn't said yes. Ask what they would like to change.");
        }
        TableSnapshot.CartSummary now = snapshot.cartSummary(visit);
        if (now.version() != read.version() || now.totalPaise() != read.totalPaise()) {
            readBacks.remove(visit.guestId());
            return error("The cart changed since you read it back. Use read_back_order again and ask the guest to confirm.");
        }
        long order = orders.place(visit, read.version(), read.totalPaise());
        readBacks.remove(visit.guestId());
        String action = "Sent your order to the kitchen (order " + order + ")";
        return new Result(ok(action + ". The kitchen will set a cooking time, which the guest sees under Orders."), action);
    }

    /** The cart version and total read back to this guest in the turn that just ended, if they can still be sent. */
    java.util.Optional<ReadBack> waitingFor(Visit visit, Turn turn) {
        ReadBack read = readBacks.get(visit.guestId());
        return read != null && read.sessionId() == visit.sessionId() && !read.at().isBefore(turn.started())
                ? java.util.Optional.of(read) : java.util.Optional.empty();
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

    /** Drops the parts of a note that only repeat a chosen preference, like "please make it less spicy". */
    static String tidyNote(String note, List<Preference> chosen) {
        List<String> kept = new ArrayList<>();
        for (String part : note.split("\\s*[.;,]\\s*")) {
            String lower = part.toLowerCase(Locale.ROOT);
            boolean repeats = chosen.stream().anyMatch(p -> lower.contains(label(p).toLowerCase(Locale.ROOT)));
            if (!part.isBlank() && !repeats && !lower.matches(".*\\bas (?:requested|asked)\\b.*")) {
                kept.add(part.strip());
            }
        }
        return String.join(", ", kept);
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
