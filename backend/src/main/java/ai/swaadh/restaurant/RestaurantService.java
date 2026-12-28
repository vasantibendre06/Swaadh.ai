package ai.swaadh.restaurant;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Passwords;
import ai.swaadh.common.Problem;
import ai.swaadh.common.Tenant;
import ai.swaadh.common.Tokens;
import ai.swaadh.model.Category;
import ai.swaadh.model.CategoryRepository;
import ai.swaadh.model.DiningTable;
import ai.swaadh.model.DiningTableRepository;
import ai.swaadh.model.OwnerAccount;
import ai.swaadh.model.OwnerAccountRepository;
import ai.swaadh.model.Restaurant;
import ai.swaadh.model.RestaurantRepository;
import ai.swaadh.model.Role;
import ai.swaadh.signin.SignInService;

/** Creating a restaurant with its owner, and the owner's settings. */
@Service
public class RestaurantService {
    public static final int MAX_TABLES = 200;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}$");
    private static final Pattern PIN = Pattern.compile("\\d{4,8}");

    public record Profile(String name, Restaurant.Kind kind, String area, String city, BigDecimal taxPercent) {}
    public record SignUp(String ownerName, String email, String password, Profile restaurant, Integer tables,
            String staffPin, String kitchenPin) {}
    public record Settings(String code, String name, Restaurant.Kind kind, String area, String city, BigDecimal taxPercent,
            int tables, String ownerName, String ownerEmail) {}

    private final RestaurantRepository restaurants;
    private final OwnerAccountRepository accounts;
    private final DiningTableRepository tables;
    private final CategoryRepository categories;
    private final SignInService signIns;
    private final LiveUpdates live;

    RestaurantService(RestaurantRepository restaurants, OwnerAccountRepository accounts, DiningTableRepository tables,
            CategoryRepository categories, SignInService signIns, LiveUpdates live) {
        this.restaurants = restaurants;
        this.accounts = accounts;
        this.tables = tables;
        this.categories = categories;
        this.signIns = signIns;
        this.live = live;
    }

    /** The restaurant of the current request. */
    public Restaurant current() {
        return restaurants.findById(Tenant.id()).orElseThrow();
    }

    /** Creates the restaurant, its tables and its owner, and signs the owner in. */
    @Transactional
    public SignInService.Result signUp(SignUp form) {
        String name = text(form.ownerName(), "Your name", 80);
        String email = SignInService.normalEmail(form.email());
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw Problem.invalid("Enter a valid email address.");
        }
        String password = form.password() == null ? "" : form.password();
        if (password.length() < 8 || password.length() > 200) {
            throw Problem.invalid("Choose a password of at least 8 characters.");
        }
        int count = form.tables() == null ? 0 : form.tables();
        if (count < 1 || count > MAX_TABLES) {
            throw Problem.invalid("Enter between 1 and " + MAX_TABLES + " tables.");
        }
        String staffPin = pin(form.staffPin(), "Staff PIN");
        String kitchenPin = pin(form.kitchenPin(), "Kitchen PIN");
        if (staffPin.equals(kitchenPin)) {
            throw Problem.invalid("Use different PINs for staff and the kitchen.");
        }
        if (accounts.existsByEmail(email)) {
            throw Problem.conflict("email_taken", "There is already an account with this email. Sign in instead.");
        }
        Restaurant restaurant = new Restaurant();
        apply(restaurant, form.restaurant());
        restaurant.code = newCode(restaurant.name);
        restaurant.staffPinHash = Passwords.hash(staffPin);
        restaurant.kitchenPinHash = Passwords.hash(kitchenPin);
        restaurant.createdAt = Instant.now();
        restaurants.save(restaurant);
        addTables(restaurant.id, count);

        OwnerAccount owner = new OwnerAccount();
        owner.restaurantId = restaurant.id;
        owner.name = name;
        owner.email = email;
        owner.passwordHash = Passwords.hash(password);
        owner.createdAt = Instant.now();
        accounts.save(owner);
        return signIns.start(Role.OWNER, restaurant.id, owner.id);
    }

    @Transactional(readOnly = true)
    public Settings settings() {
        Restaurant r = current();
        OwnerAccount owner = accounts.findFirstByRestaurantId(r.id).orElse(null);
        return new Settings(r.code, r.name, r.kind, r.area, r.city, BigDecimal.valueOf(r.taxBasisPoints).movePointLeft(2)
                .stripTrailingZeros(), tables.countByRestaurantId(r.id), owner == null ? null : owner.name,
                owner == null ? null : owner.email);
    }

    @Transactional
    public void updateProfile(Profile profile) {
        apply(current(), profile);
        live.changed(LiveUpdates.MENU, LiveUpdates.STAFF, LiveUpdates.KITCHEN);
    }

    /** A new PIN signs out every device that used the old one. Either PIN may be left out. */
    @Transactional
    public void changePins(String staffPin, String kitchenPin) {
        Restaurant r = current();
        String staff = staffPin == null || staffPin.isBlank() ? null : pin(staffPin, "Staff PIN");
        String kitchen = kitchenPin == null || kitchenPin.isBlank() ? null : pin(kitchenPin, "Kitchen PIN");
        if (staff == null && kitchen == null) {
            throw Problem.invalid("Enter a new PIN.");
        }
        if (staff != null && (staff.equals(kitchen) || kitchen == null && Passwords.matches(staff, r.kitchenPinHash))
                || kitchen != null && staff == null && Passwords.matches(kitchen, r.staffPinHash)) {
            throw Problem.invalid("Use different PINs for staff and the kitchen.");
        }
        if (staff != null) {
            r.staffPinHash = Passwords.hash(staff);
            signIns.signOutEveryone(r.id, Role.STAFF);
        }
        if (kitchen != null) {
            r.kitchenPinHash = Passwords.hash(kitchen);
            signIns.signOutEveryone(r.id, Role.KITCHEN);
        }
    }

    /** Adds tables after the highest number. Each gets its own secret QR code. */
    @Transactional
    public int addTables(long restaurantId, int count) {
        int existing = tables.countByRestaurantId(restaurantId);
        if (count < 1 || existing + count > MAX_TABLES) {
            throw Problem.invalid("A restaurant can have up to " + MAX_TABLES + " tables. You have " + existing + ".");
        }
        int next = tables.findByRestaurantIdOrderByNumber(restaurantId).stream().mapToInt(t -> t.number).max().orElse(0) + 1;
        for (int i = 0; i < count; i++) {
            DiningTable table = new DiningTable();
            table.restaurantId = restaurantId;
            table.number = next + i;
            table.qrToken = Tokens.random();
            tables.save(table);
        }
        Tenant.current().ifPresent(id -> live.changed(LiveUpdates.STAFF));
        return count;
    }

    /** A new section of the menu, at the end. */
    @Transactional
    public long addCategory(String rawName) {
        long restaurantId = Tenant.id();
        String name = text(rawName, "Section name", 60);
        return categories.findByRestaurantIdAndNameIgnoreCase(restaurantId, name).map(c -> c.id).orElseGet(() -> {
            Category category = new Category();
            category.restaurantId = restaurantId;
            category.name = name;
            category.sortOrder = categories.findByRestaurantIdOrderBySortOrder(restaurantId).size();
            categories.save(category);
            live.changed(LiveUpdates.MENU, LiveUpdates.KITCHEN, LiveUpdates.STAFF);
            return category.id;
        });
    }

    private void apply(Restaurant r, Profile p) {
        if (p == null) {
            throw Problem.invalid("Enter your restaurant's details.");
        }
        r.name = text(p.name(), "Restaurant name", 80);
        if (p.kind() == null) {
            throw Problem.invalid("Choose what kind of place it is.");
        }
        r.kind = p.kind();
        r.area = text(p.area(), "Area", 80);
        r.city = text(p.city(), "City", 60);
        BigDecimal tax = p.taxPercent();
        if (tax == null || tax.signum() < 0 || tax.compareTo(BigDecimal.valueOf(28)) > 0 || tax.stripTrailingZeros().scale() > 2) {
            throw Problem.invalid("Enter a tax rate between 0 and 28 percent.");
        }
        r.taxBasisPoints = tax.movePointRight(2).intValueExact();
    }

    /** A short code from the name, such as "chai-point", with a number added if it is taken. */
    String newCode(String name) {
        String base = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (base.length() > 30) {
            base = base.substring(0, 30).replaceAll("-$", "");
        }
        if (base.length() < 3) {
            base = "restaurant";
        }
        String code = base;
        for (int n = 2; restaurants.existsByCode(code); n++) {
            code = base + "-" + n;
        }
        return code;
    }

    static String text(String value, String field, int max) {
        String v = value == null ? "" : value.strip();
        if (v.isEmpty() || v.length() > max) {
            throw Problem.invalid(field + " must be 1 to " + max + " characters.");
        }
        return v;
    }

    private static String pin(String value, String field) {
        if (value == null || !PIN.matcher(value).matches()) {
            throw Problem.invalid(field + " must be 4 to 8 digits.");
        }
        return value;
    }
}
