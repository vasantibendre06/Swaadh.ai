package ai.swaadh.ordering;

import ai.swaadh.common.Tenant;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.CartItem;
import ai.swaadh.model.CartItemRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.Preference;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;

/** The cart shared by everyone at a table. */
@Service
public class CartService {
    private static final int MAX_QUANTITY = 20;
    private static final int MAX_LINES = 40;
    private static final int MAX_NOTE = 200;

    private final TableSessionRepository sessions;
    private final CartItemRepository cart;
    private final DishRepository dishes;
    private final LiveUpdates live;

    CartService(TableSessionRepository sessions, CartItemRepository cart, DishRepository dishes, LiveUpdates live) {
        this.sessions = sessions;
        this.cart = cart;
        this.dishes = dishes;
        this.live = live;
    }

    @Transactional
    public void add(Visit visit, long dishId, int quantity, List<Preference> wanted, String noteText) {
        TableSession session = lockOpen(visit);
        Dish dish = dishes.findById(dishId).filter(d -> d.restaurantId == Tenant.id()).orElseThrow(() -> Problem.notFound("That dish isn't on the menu."));
        if (!dish.available) {
            throw Problem.conflict("sold_out", dish.name + " is sold out.");
        }
        List<Preference> preferences = checkPreferences(dish, wanted);
        String note = checkNote(noteText);
        List<CartItem> lines = cart.findBySessionIdOrderById(session.id);
        CartItem same = lines.stream().filter(line -> line.dishId == dishId && line.guestId == visit.guestId()
                && line.preferences.equals(preferences) && line.note.equals(note)).findFirst().orElse(null);
        if (same != null) {
            same.quantity = checkQuantity(same.quantity + quantity, quantity);
        } else {
            if (lines.size() >= MAX_LINES) {
                throw Problem.conflict("cart_full", "The cart is full. Please place this order first.");
            }
            CartItem line = new CartItem();
            line.sessionId = session.id;
            line.dishId = dishId;
            line.guestId = visit.guestId();
            line.quantity = checkQuantity(quantity, quantity);
            line.preferences = preferences;
            line.note = note;
            cart.save(line);
        }
        changed(session);
    }

    @Transactional
    public void setQuantity(Visit visit, long lineId, int quantity) {
        TableSession session = lockOpen(visit);
        line(session, lineId).quantity = checkQuantity(quantity, quantity);
        changed(session);
    }

    /** Changes how a dish in the cart is made: the quick options and the note for the kitchen. */
    @Transactional
    public void customise(Visit visit, long lineId, List<Preference> wanted, String noteText) {
        TableSession session = lockOpen(visit);
        CartItem line = line(session, lineId);
        Dish dish = dishes.findById(line.dishId).orElseThrow();
        line.preferences = checkPreferences(dish, wanted);
        line.note = checkNote(noteText);
        changed(session);
    }

    @Transactional
    public void remove(Visit visit, long lineId) {
        TableSession session = lockOpen(visit);
        cart.delete(line(session, lineId));
        changed(session);
    }

    private CartItem line(TableSession session, long lineId) {
        return cart.findByIdAndSessionId(lineId, session.id)
                .orElseThrow(() -> Problem.notFound("That item is no longer in the cart."));
    }

    static List<Preference> checkPreferences(Dish dish, List<Preference> wanted) {
        List<Preference> preferences = wanted == null ? List.of() : wanted.stream().distinct().sorted().toList();
        if (!dish.preferences.containsAll(preferences)) {
            throw Problem.invalid("That preference isn't offered for " + dish.name + ". Add a note instead.");
        }
        return preferences;
    }

    static String checkNote(String text) {
        String note = text == null ? "" : text.strip();
        if (note.length() > MAX_NOTE) {
            throw Problem.invalid("Please keep the note under " + MAX_NOTE + " characters.");
        }
        return note;
    }

    private static int checkQuantity(int total, int asked) {
        if (asked < 1 || total < 1 || total > MAX_QUANTITY) {
            throw Problem.invalid("Choose between 1 and " + MAX_QUANTITY + ".");
        }
        return total;
    }

    private TableSession lockOpen(Visit visit) {
        return OrderService.lockOpen(sessions, visit);
    }

    private void changed(TableSession session) {
        session.cartVersion++;
        live.changed(LiveUpdates.table(session.tableId));
    }
}
