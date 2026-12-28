package ai.swaadh.restaurant;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.ai.ChatModel;
import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.common.Tenant;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a photo of a printed menu into a draft for the owner to check. Nothing reaches guests until the owner has
 * looked at every line and pressed Add. A price the model can't read stays empty for the owner to fill in.
 */
@Service
public class MenuCards {
    private static final Logger log = LoggerFactory.getLogger(MenuCards.class);
    public static final int MAX_PHOTO_BYTES = 6 * 1024 * 1024;
    private static final int MAX_ITEMS = 300;

    public record DraftItem(String section, String name, BigDecimal price, String description, Boolean vegetarian,
            Boolean alcohol) {}
    public record Draft(List<DraftItem> items) {}
    public record ImportItem(String section, String name, BigDecimal price, String description, Boolean vegetarian,
            Boolean alcohol) {}
    public record Imported(int added, List<String> skipped) {}

    static final String INSTRUCTIONS = """
            This is a photo of a printed restaurant or cafe menu. Write down every dish and drink on it.
            Answer with JSON only, in this shape:
            {"items": [{"section": "Starters", "name": "Paneer Tikka", "price": 280, "description": "", "vegetarian": true, "alcohol": false}]}
            Rules:
            - Copy names and prices exactly as printed. Never guess or invent a dish or a price.
            - price is a number in rupees. If you can't read a price, use null.
            - If a dish has several sizes or prices, write one item for each, such as "Cold Coffee (Large)".
            - section is the heading the item is printed under, or "" if there is none.
            - description is the short line printed under the name, or "".
            - vegetarian: true if it is marked or obviously vegetarian (green mark, "veg"), false if it has meat, fish or egg, null if unsure.
            - alcohol: true for beer, wine, spirits and cocktails with alcohol.
            - Skip prices of add-ons, taxes, phone numbers and addresses.""";

    private final ChatModel model;
    private final JsonMapper json;
    private final DishRepository dishes;
    private final RestaurantService restaurants;
    private final LiveUpdates live;

    MenuCards(ChatModel model, JsonMapper json, DishRepository dishes, RestaurantService restaurants, LiveUpdates live) {
        this.model = model;
        this.json = json;
        this.dishes = dishes;
        this.restaurants = restaurants;
        this.live = live;
    }

    public Draft read(byte[] photo) {
        if (photo == null || photo.length == 0 || photo.length > MAX_PHOTO_BYTES) {
            throw Problem.invalid("Please use a photo under 6 MB.");
        }
        if (!model.ready()) {
            throw Problem.unavailable("ai_unavailable",
                    "The AI that reads menus isn't running right now. You can still add dishes by hand.");
        }
        String answer;
        try {
            answer = model.readPicture(INSTRUCTIONS, photo);
        } catch (ChatModel.Unavailable e) {
            log.warn("Reading a menu photo failed: {}", e.getMessage());
            String why = String.valueOf(e.getMessage());
            if (why.contains("refused (429)")) {
                throw Problem.unavailable("ai_unavailable",
                        "The free AI has reached its limit for now. Try again in a few minutes, or add dishes by hand.");
            }
            if (why.contains("refused (400)") || why.contains("refused (404)")) {
                throw Problem.unavailable("ai_unavailable", "The AI model set up for reading menus can't read photos. "
                        + "Set AI_VISION_MODEL to a model that reads pictures, or add dishes by hand.");
            }
            throw Problem.unavailable("ai_unavailable",
                    "The AI couldn't read this photo just now. Try again, or add dishes by hand.");
        }
        List<DraftItem> items = parse(answer);
        if (items.isEmpty()) {
            throw Problem.invalid("No dishes could be read from this photo. Try a sharper, straight-on photo in good light.");
        }
        return new Draft(items);
    }

    /** Takes what the model wrote, keeping only well-formed lines. */
    List<DraftItem> parse(String answer) {
        List<DraftItem> items = new ArrayList<>();
        JsonNode root;
        try {
            root = json.readTree(answer == null ? "" : answer.strip());
        } catch (RuntimeException e) {
            log.warn("The menu reader didn't answer with JSON");
            return items;
        }
        JsonNode list = root.isArray() ? root : root.path("items");
        for (JsonNode node : list) {
            String name = clip(node.path("name").asString(""), 100);
            if (name.isEmpty() || items.size() >= MAX_ITEMS) {
                continue;
            }
            BigDecimal price = null;
            JsonNode p = node.path("price");
            if (p.isNumber() || p.isString()) {
                try {
                    BigDecimal value = new BigDecimal(p.asString().replaceAll("[^0-9.]", ""));
                    if (value.signum() >= 0 && value.compareTo(BigDecimal.valueOf(100_000)) <= 0) {
                        price = value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
                    }
                } catch (NumberFormatException e) {
                    price = null;
                }
            }
            items.add(new DraftItem(clip(node.path("section").asString(""), 60), name, price,
                    clip(node.path("description").asString(""), 500), bool(node.path("vegetarian")), bool(node.path("alcohol"))));
        }
        return items;
    }

    /** Adds the lines the owner checked. Sections are made as needed; a dish already on the menu is skipped. */
    @Transactional
    public Imported add(List<ImportItem> items) {
        if (items == null || items.isEmpty()) {
            throw Problem.invalid("Choose at least one dish to add.");
        }
        if (items.size() > MAX_ITEMS) {
            throw Problem.invalid("Add at most " + MAX_ITEMS + " dishes at a time.");
        }
        long restaurantId = Tenant.id();
        List<String> skipped = new ArrayList<>();
        int added = 0;
        for (ImportItem item : items) {
            String name = RestaurantService.text(item.name(), "Dish name", 100);
            if (item.price() == null || item.price().signum() < 0 || item.price().compareTo(BigDecimal.valueOf(100_000)) > 0
                    || item.price().stripTrailingZeros().scale() > 2) {
                throw Problem.invalid("Enter a price for " + name + " between ₹0 and ₹1,00,000.");
            }
            if (item.vegetarian() == null) {
                throw Problem.invalid("Say whether " + name + " is vegetarian.");
            }
            if (dishes.existsByRestaurantIdAndNameIgnoreCase(restaurantId, name)) {
                skipped.add(name);
                continue;
            }
            String section = item.section() == null || item.section().isBlank() ? "Menu" : item.section();
            long categoryId = restaurants.addCategory(section);
            Dish dish = new Dish();
            dish.restaurantId = restaurantId;
            dish.categoryId = categoryId;
            dish.name = name;
            dish.description = clip(item.description() == null ? "" : item.description(), 500);
            dish.taste = "";
            dish.pricePaise = item.price().movePointRight(2).longValueExact();
            dish.vegetarian = item.vegetarian();
            dish.spiceLevel = 0;
            dish.ingredients = List.of();
            dish.allergens = List.of();
            dish.preferences = List.of();
            dish.prepMinutes = 15;
            dish.alcohol = Boolean.TRUE.equals(item.alcohol());
            dish.available = true;
            dish.sortOrder = dishes.countByCategoryId(categoryId);
            dishes.save(dish);
            added++;
        }
        live.changed(LiveUpdates.MENU, LiveUpdates.KITCHEN, LiveUpdates.STAFF);
        return new Imported(added, skipped);
    }

    private static Boolean bool(JsonNode node) {
        return node.isBoolean() ? node.asBoolean() : null;
    }

    private static String clip(String text, int max) {
        String t = text.strip().replaceAll("\\s+", " ");
        return t.length() > max ? t.substring(0, max) : t;
    }
}
