package ai.swaadh.config;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.Passwords;
import ai.swaadh.common.Tokens;
import ai.swaadh.model.Category;
import ai.swaadh.model.CategoryRepository;
import ai.swaadh.model.DiningTable;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.OwnerAccount;
import ai.swaadh.model.OwnerAccountRepository;
import ai.swaadh.model.Preference;
import ai.swaadh.model.Restaurant;
import ai.swaadh.model.RestaurantRepository;
import tools.jackson.databind.json.JsonMapper;

/**
 * At start-up: an empty database gets the sample restaurant; a database from before restaurant accounts gets its
 * one restaurant's name, tax rate and PINs from the settings. Never changes a restaurant that is already set up.
 */
@Component
class SampleDataLoader implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(SampleDataLoader.class);
    private static final AppSettings.Pins DEVELOPMENT = new AppSettings.Pins("1111", "2222");

    record SampleData(SampleRestaurant restaurant, SampleOwner owner, int tables, List<SampleCategory> categories) {}
    record SampleRestaurant(String name, String code, Restaurant.Kind kind, String area, String city) {}
    record SampleOwner(String name, String email, String password) {}
    record SampleCategory(String name, List<SampleDish> dishes) {}
    record SampleDish(String name, BigDecimal price, boolean vegetarian, int spice, int prepMinutes, String description,
            String taste, List<String> ingredients, List<String> allergens, List<Preference> preferences,
            Boolean alcohol, Boolean available) {}

    private final AppSettings settings;
    private final JsonMapper json;
    private final RestaurantRepository restaurants;
    private final OwnerAccountRepository accounts;
    private final DiningTableRepository tables;
    private final CategoryRepository categories;
    private final DishRepository dishes;
    /** Running on the internet behind a proxy, rather than on a Wi-Fi network. */
    private final boolean online;

    SampleDataLoader(AppSettings settings, JsonMapper json, RestaurantRepository restaurants, OwnerAccountRepository accounts,
            DiningTableRepository tables, CategoryRepository categories, DishRepository dishes,
            @org.springframework.beans.factory.annotation.Value("${server.forward-headers-strategy:none}") String forwardHeaders) {
        this.online = "framework".equalsIgnoreCase(forwardHeaders) || "native".equalsIgnoreCase(forwardHeaders);
        this.settings = settings;
        this.json = json;
        this.restaurants = restaurants;
        this.accounts = accounts;
        this.tables = tables;
        this.categories = categories;
        this.dishes = dishes;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws IOException {
        SampleData data;
        try (InputStream file = settings.sampleData().getInputStream()) {
            data = json.readValue(file, SampleData.class);
        }
        boolean development = settings.pins().equals(DEVELOPMENT);
        if (development && online) {
            // 1111 and 2222 are written in the public code; online they would let anyone into the demo restaurant.
            throw new IllegalStateException("Online (FORWARD_HEADERS=framework) the demo restaurant needs its own PINs: "
                    + "set KITCHEN_PIN and STAFF_PIN to something other than the development PINs.");
        }
        if (restaurants.count() == 0) {
            Restaurant restaurant = new Restaurant();
            restaurant.code = data.restaurant().code();
            restaurant.kind = data.restaurant().kind();
            restaurant.area = data.restaurant().area();
            restaurant.city = data.restaurant().city();
            restaurant.createdAt = Instant.now();
            adopt(restaurant);
            restaurants.save(restaurant);
            load(restaurant.id, data);
        }
        for (Restaurant restaurant : restaurants.findAll()) {
            if (restaurant.staffPinHash == null || restaurant.kitchenPinHash == null) {
                adopt(restaurant);
                log.info("Set up {} from the settings.", restaurant.name);
            }
        }
        Restaurant first = restaurants.findAll().stream().min((a, b) -> Long.compare(a.id, b.id)).orElseThrow();
        if (accounts.findFirstByRestaurantId(first.id).isEmpty()) {
            if (development && !accounts.existsByEmail(data.owner().email())) {
                OwnerAccount owner = new OwnerAccount();
                owner.restaurantId = first.id;
                owner.name = data.owner().name();
                owner.email = data.owner().email();
                owner.passwordHash = Passwords.hash(data.owner().password());
                owner.createdAt = Instant.now();
                accounts.save(owner);
                log.info("Created the development owner sign-in for {} (see sample-data/restaurant.json).", first.name);
            } else {
                log.warn("{} has no owner account yet. Create one by signing up, or start once with the development PINs.",
                        first.name);
            }
        }
        if (development) {
            log.warn("Using the development PINs for {}. Change them in Settings before real use.", first.name);
        }
    }

    /** Name, tax and PINs from the settings, for the restaurant that existed before accounts. */
    private void adopt(Restaurant restaurant) {
        restaurant.name = settings.restaurantName();
        restaurant.taxBasisPoints = settings.taxBasisPoints();
        restaurant.kitchenPinHash = Passwords.hash(settings.pins().kitchen());
        restaurant.staffPinHash = Passwords.hash(settings.pins().staff());
    }

    private void load(long restaurantId, SampleData data) {
        for (int number = 1; number <= data.tables(); number++) {
            DiningTable table = new DiningTable();
            table.restaurantId = restaurantId;
            table.number = number;
            table.qrToken = Tokens.random();
            tables.save(table);
        }
        int categoryOrder = 0;
        for (SampleCategory sample : data.categories()) {
            Category category = new Category();
            category.restaurantId = restaurantId;
            category.name = sample.name();
            category.sortOrder = categoryOrder++;
            categories.save(category);
            int dishOrder = 0;
            for (SampleDish d : sample.dishes()) {
                Dish dish = new Dish();
                dish.restaurantId = restaurantId;
                dish.categoryId = category.id;
                dish.name = d.name();
                dish.description = d.description();
                dish.taste = d.taste();
                dish.pricePaise = d.price().movePointRight(2).longValueExact();
                dish.vegetarian = d.vegetarian();
                dish.spiceLevel = d.spice();
                dish.ingredients = d.ingredients();
                dish.allergens = d.allergens();
                dish.preferences = d.preferences();
                dish.prepMinutes = d.prepMinutes();
                dish.alcohol = Boolean.TRUE.equals(d.alcohol());
                dish.available = !Boolean.FALSE.equals(d.available());
                dish.sortOrder = dishOrder++;
                dishes.save(dish);
            }
        }
        log.info("Loaded the sample restaurant: {} tables, {} dishes", data.tables(), dishes.count());
    }
}
