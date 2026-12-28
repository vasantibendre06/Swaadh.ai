package ai.swaadh.signin;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import ai.swaadh.common.Passwords;
import ai.swaadh.common.Problem;
import ai.swaadh.common.Tokens;
import ai.swaadh.model.OwnerAccount;
import ai.swaadh.model.OwnerAccountRepository;
import ai.swaadh.model.PinAttempt;
import ai.swaadh.model.PinAttemptRepository;
import ai.swaadh.model.Restaurant;
import ai.swaadh.model.RestaurantRepository;
import ai.swaadh.model.Role;
import ai.swaadh.model.SignIn;
import ai.swaadh.model.SignInRepository;

/**
 * Staff and kitchen devices sign in with their restaurant's code and PIN. Owners sign in with email and password.
 * Wrong tries are limited per device and per restaurant or account, and an unknown code or email gets the same
 * answer as a wrong PIN or password.
 */
@Service
public class SignInService {
    public static final Duration STAYS_SIGNED_IN = Duration.ofHours(16);
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int WRONG_PINS_PER_DEVICE = 5;
    /** Stops guessing one restaurant's PIN from many devices at once. */
    private static final int WRONG_PINS_PER_RESTAURANT = 30;
    private static final int WRONG_PASSWORDS_PER_DEVICE = 10;
    private static final int WRONG_PASSWORDS_PER_ACCOUNT = 5;

    public enum App { KITCHEN, STAFF }
    public record Result(String token, Role role, long restaurantId) {}
    public record Who(Role role, long restaurantId, Long accountId) {}

    private final SignInRepository signIns;
    private final PinAttemptRepository attempts;
    private final RestaurantRepository restaurants;
    private final OwnerAccountRepository accounts;
    private final TransactionTemplate transaction;

    SignInService(SignInRepository signIns, PinAttemptRepository attempts, RestaurantRepository restaurants,
            OwnerAccountRepository accounts, TransactionTemplate transaction) {
        this.signIns = signIns;
        this.attempts = attempts;
        this.restaurants = restaurants;
        this.accounts = accounts;
        this.transaction = transaction;
    }

    /** One at a time, with each wrong try saved before the next starts, so parallel guesses can't beat the limits. */
    public synchronized Result signIn(App app, String code, String pin, String address) {
        Instant since = Instant.now().minus(WINDOW);
        Optional<Restaurant> restaurant = restaurants.findByCode(normalCode(code));
        String prefix = "PIN:" + app.name() + ":";
        String key = prefix + restaurant.map(r -> r.id).orElse(0L);
        if (attempts.countByAppStartingWithAndAddressAndAttemptedAtAfter(prefix, address, since) >= WRONG_PINS_PER_DEVICE
                || attempts.countByAppAndAttemptedAtAfter(key, since) >= WRONG_PINS_PER_RESTAURANT) {
            throw Problem.tooMany("Too many wrong PINs. Try again in 15 minutes.");
        }
        String hash = restaurant.map(r -> app == App.KITCHEN ? r.kitchenPinHash : r.staffPinHash).orElse(null);
        if (!Passwords.matches(pin, hash)) {
            wrong(key, address);
            throw Problem.signIn("Wrong restaurant code or PIN.");
        }
        Role role = app == App.KITCHEN ? Role.KITCHEN : Role.STAFF;
        return transaction.execute(status -> {
            attempts.deleteByAppStartingWithAndAddress(prefix, address);
            return start(role, restaurant.get().id, null);
        });
    }

    public synchronized Result signInOwner(String email, String password, String address) {
        Instant since = Instant.now().minus(WINDOW);
        String account = Tokens.hash(normalEmail(email));
        if (attempts.countByAppAndAddressAndAttemptedAtAfter("PASSWORD", address, since) >= WRONG_PASSWORDS_PER_DEVICE
                || attempts.countByAppAndAddressAndAttemptedAtAfter("ACCOUNT", account, since) >= WRONG_PASSWORDS_PER_ACCOUNT) {
            throw Problem.tooMany("Too many wrong passwords. Try again in 15 minutes.");
        }
        Optional<OwnerAccount> owner = accounts.findByEmail(normalEmail(email));
        if (!Passwords.matches(password, owner.map(o -> o.passwordHash).orElse(null))) {
            wrong("PASSWORD", address);
            wrong("ACCOUNT", account);
            throw Problem.signIn("Wrong email or password.");
        }
        return transaction.execute(status -> {
            attempts.deleteByAppAndAddress("PASSWORD", address);
            attempts.deleteByAppAndAddress("ACCOUNT", account);
            return start(Role.OWNER, owner.get().restaurantId, owner.get().id);
        });
    }

    private static final int SIGN_UPS_PER_DEVICE = 10;

    /** Stops one device creating restaurants in bulk. */
    public synchronized void allowSignUp(String address) {
        if (attempts.countByAppAndAddressAndAttemptedAtAfter("SIGNUP", address, Instant.now().minus(WINDOW)) >= SIGN_UPS_PER_DEVICE) {
            throw Problem.tooMany("Too many new accounts from this device. Try again in 15 minutes.");
        }
        wrong("SIGNUP", address);
    }

    /** Signs a device in. Call inside a transaction. */
    public Result start(Role role, long restaurantId, Long accountId) {
        String token = Tokens.random();
        signIns.deleteByExpiresAtBefore(Instant.now());
        attempts.deleteByAttemptedAtBefore(Instant.now().minus(WINDOW));
        SignIn signIn = new SignIn();
        signIn.tokenHash = Tokens.hash(token);
        signIn.role = role;
        signIn.restaurantId = restaurantId;
        signIn.accountId = accountId;
        signIn.expiresAt = Instant.now().plus(STAYS_SIGNED_IN);
        signIns.save(signIn);
        return new Result(token, role, restaurantId);
    }

    public Optional<Who> who(String token) {
        return token == null ? Optional.empty()
                : signIns.findByTokenHashAndExpiresAtAfter(Tokens.hash(token), Instant.now())
                        .map(found -> new Who(found.role, found.restaurantId, found.accountId));
    }

    public void signOut(String token) {
        if (token != null) {
            transaction.executeWithoutResult(status -> signIns.deleteByTokenHash(Tokens.hash(token)));
        }
    }

    /** After a PIN changes, devices signed in with the old one must sign in again. Call inside a transaction. */
    public void signOutEveryone(long restaurantId, Role role) {
        signIns.deleteByRestaurantIdAndRole(restaurantId, role);
    }

    private void wrong(String app, String address) {
        transaction.executeWithoutResult(status -> {
            PinAttempt wrong = new PinAttempt();
            wrong.app = app;
            wrong.address = address;
            wrong.attemptedAt = Instant.now();
            attempts.save(wrong);
        });
    }

    public static String normalCode(String code) {
        return code == null ? "" : code.strip().toLowerCase(Locale.ROOT);
    }

    public static String normalEmail(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }
}
