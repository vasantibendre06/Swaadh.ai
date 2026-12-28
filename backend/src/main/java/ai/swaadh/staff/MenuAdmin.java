package ai.swaadh.staff;

import ai.swaadh.common.Tenant;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.CategoryRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.Preference;

/** The owner adding and editing dishes. Old bills keep the name and price they were ordered at. */
@Service
class MenuAdmin {
    record DishForm(Long categoryId, String name, String description, String taste, BigDecimal price, Boolean vegetarian,
            Integer spiceLevel, List<String> ingredients, List<String> allergens, List<Preference> preferences,
            Integer prepMinutes, Boolean alcohol, Boolean available) {}

    private final DishRepository dishes;
    private final CategoryRepository categories;
    private final LiveUpdates live;

    MenuAdmin(DishRepository dishes, CategoryRepository categories, LiveUpdates live) {
        this.dishes = dishes;
        this.categories = categories;
        this.live = live;
    }

    @Transactional
    long create(DishForm form) {
        Dish dish = new Dish();
        dish.restaurantId = Tenant.id();
        fill(dish, form);
        if (dishes.existsByRestaurantIdAndNameIgnoreCase(dish.restaurantId, dish.name)) {
            throw Problem.conflict("duplicate", "There is already a dish called " + dish.name + ".");
        }
        dish.sortOrder = dishes.countByCategoryId(dish.categoryId);
        dishes.save(dish);
        live.changed(LiveUpdates.MENU, LiveUpdates.KITCHEN, LiveUpdates.STAFF);
        return dish.id;
    }

    @Transactional
    void update(long id, DishForm form) {
        Dish dish = dishes.findById(id).filter(d -> d.restaurantId == Tenant.id()).orElseThrow(() -> Problem.notFound("That dish isn't on the menu."));
        long oldCategory = dish.categoryId;
        fill(dish, form);
        if (dishes.existsByRestaurantIdAndNameIgnoreCaseAndIdNot(dish.restaurantId, dish.name, id)) {
            throw Problem.conflict("duplicate", "There is already a dish called " + dish.name + ".");
        }
        if (dish.categoryId != oldCategory) {
            dish.sortOrder = dishes.countByCategoryId(dish.categoryId);
        }
        live.changed(LiveUpdates.MENU, LiveUpdates.KITCHEN, LiveUpdates.STAFF);
    }

    private void fill(Dish dish, DishForm form) {
        if (form.categoryId() == null || categories.findById(form.categoryId()).filter(c -> c.restaurantId == Tenant.id()).isEmpty()) {
            throw Problem.invalid("Choose a section of the menu.");
        }
        dish.categoryId = form.categoryId();
        dish.name = text(form.name(), "Name", 1, 100);
        dish.description = text(form.description(), "Description", 1, 500);
        dish.taste = text(form.taste(), "Taste", 1, 200);
        if (form.price() == null || form.price().signum() < 0 || form.price().compareTo(BigDecimal.valueOf(100_000)) > 0
                || form.price().stripTrailingZeros().scale() > 2) {
            throw Problem.invalid("Enter a price between ₹0 and ₹1,00,000, with at most 2 decimal places.");
        }
        dish.pricePaise = form.price().movePointRight(2).longValue();
        dish.vegetarian = required(form.vegetarian(), "Vegetarian");
        dish.spiceLevel = number(form.spiceLevel(), "Spice level", 0, 3);
        dish.prepMinutes = number(form.prepMinutes(), "Prep time", 0, 180);
        dish.ingredients = list(form.ingredients(), "ingredient", 1);
        dish.allergens = list(form.allergens(), "allergen", 0);
        dish.preferences = form.preferences() == null ? List.of() : form.preferences().stream().distinct().sorted().toList();
        dish.alcohol = required(form.alcohol(), "Alcohol");
        dish.available = required(form.available(), "Available");
    }

    private static String text(String value, String field, int min, int max) {
        String text = value == null ? "" : value.strip();
        if (text.length() < min || text.length() > max) {
            throw Problem.invalid(field + (text.isEmpty() ? " is needed." : " must be under " + max + " characters."));
        }
        return text;
    }

    private static int number(Integer value, String field, int min, int max) {
        if (value == null || value < min || value > max) {
            throw Problem.invalid(field + " must be between " + min + " and " + max + ".");
        }
        return value;
    }

    private static boolean required(Boolean value, String field) {
        if (value == null) {
            throw Problem.invalid(field + " must be yes or no.");
        }
        return value;
    }

    /** Each entry is kept on its own line in the database, so line breaks inside an entry aren't allowed. */
    private static List<String> list(List<String> values, String what, int min) {
        List<String> clean = values == null ? List.of()
                : values.stream().map(v -> v == null ? "" : v.replaceAll("\\s+", " ").strip()).filter(v -> !v.isEmpty())
                        .distinct().toList();
        if (clean.size() < min) {
            throw Problem.invalid("Add at least one " + what + ".");
        }
        if (clean.size() > 30 || clean.stream().anyMatch(v -> v.length() > 60)) {
            throw Problem.invalid("Use up to 30 " + what + "s, each under 60 characters.");
        }
        if (String.join("\n", clean).length() > (what.equals("allergen") ? 500 : 1000)) {
            throw Problem.invalid("The " + what + " list is too long.");
        }
        return clean;
    }
}
