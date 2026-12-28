package ai.swaadh.ordering;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.config.AppSettings;
import ai.swaadh.model.CartItem;
import ai.swaadh.model.CartItemRepository;
import ai.swaadh.model.CustomerOrder;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.OrderItem;
import ai.swaadh.model.OrderItemRepository;
import ai.swaadh.model.OrderItemStatus;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.TableSession;
import ai.swaadh.model.TableSessionRepository;

/** Turns a cart into an order, and adds up bills. */
@Service
public class OrderService {
    private final ai.swaadh.restaurant.RestaurantService restaurants;
    private final TableSessionRepository sessions;
    private final CartItemRepository cart;
    private final DishRepository dishes;
    private final CustomerOrderRepository orders;
    private final OrderItemRepository items;
    private final AppSettings settings;
    private final LiveUpdates live;

    OrderService(TableSessionRepository sessions, CartItemRepository cart, DishRepository dishes,
            CustomerOrderRepository orders, OrderItemRepository items, AppSettings settings, LiveUpdates live, ai.swaadh.restaurant.RestaurantService restaurants) {
        this.restaurants = restaurants;
        this.sessions = sessions;
        this.cart = cart;
        this.dishes = dishes;
        this.orders = orders;
        this.items = items;
        this.settings = settings;
        this.live = live;
    }

    /**
     * Sends the cart to the kitchen. The guest sends back the cart version and total they were looking at.
     * If two people tap at once, the second waits for the lock and gets the first one's order back.
     */
    @Transactional
    public long place(Visit visit, long cartVersion, long expectedTotalPaise) {
        TableSession session = lockOpen(sessions, visit);
        Optional<CustomerOrder> already = orders.findBySessionIdAndCartVersion(session.id, cartVersion);
        if (already.isPresent()) {
            return already.get().id;
        }
        List<CartItem> lines = cart.findBySessionIdOrderById(session.id);
        if (lines.isEmpty()) {
            throw Problem.conflict("cart_empty", "The cart is empty.");
        }
        if (session.cartVersion != cartVersion) {
            throw Problem.conflict("cart_changed", "Someone just changed the cart. Please check it and try again.");
        }
        Map<Long, Dish> byId = dishesFor(lines);
        String soldOut = lines.stream().map(line -> byId.get(line.dishId)).filter(dish -> !dish.available)
                .map(dish -> dish.name).distinct().collect(Collectors.joining(", "));
        if (!soldOut.isEmpty()) {
            throw Problem.conflict("sold_out", "Sold out: " + soldOut + ". Please remove it to continue.");
        }
        if (cartBill(lines, byId).totalPaise() != expectedTotalPaise) {
            throw Problem.conflict("price_changed", "A price just changed. Please check the total and try again.");
        }

        CustomerOrder order = new CustomerOrder();
        order.sessionId = session.id;
        order.guestId = visit.guestId();
        order.cartVersion = cartVersion;
        order.status = OrderStatus.NEW;
        order.placedAt = Instant.now();
        orders.save(order);
        for (CartItem line : lines) {
            Dish dish = byId.get(line.dishId);
            OrderItem item = new OrderItem();
            item.orderId = order.id;
            item.dishId = dish.id;
            item.dishName = dish.name;
            item.unitPricePaise = dish.pricePaise;
            item.taxBasisPoints = restaurants.current().taxBasisPoints;
            item.alcohol = dish.alcohol;
            item.quantity = line.quantity;
            item.preferences = line.preferences;
            item.note = line.note;
            item.status = OrderItemStatus.ACTIVE;
            items.save(item);
        }
        cart.deleteAll(lines);
        session.cartVersion++;
        live.changed(LiveUpdates.table(session.tableId), LiveUpdates.KITCHEN, LiveUpdates.STAFF);
        return order.id;
    }

    public Map<Long, Dish> dishesFor(List<CartItem> lines) {
        return dishes.findAllById(lines.stream().map(line -> line.dishId).distinct().toList()).stream()
                .collect(Collectors.toMap(dish -> dish.id, Function.identity()));
    }

    public Bill cartBill(List<CartItem> lines, Map<Long, Dish> byId) {
        return Bill.of(lines.stream().map(line ->
                new Bill.Line(byId.get(line.dishId).pricePaise, line.quantity, restaurants.current().taxBasisPoints)).toList());
    }

    public Bill bill(List<OrderItem> ordered) {
        return Bill.of(ordered.stream().filter(item -> item.status == OrderItemStatus.ACTIVE)
                .map(item -> new Bill.Line(item.unitPricePaise, item.quantity, item.taxBasisPoints)).toList());
    }

    public List<OrderItem> itemsOf(List<CustomerOrder> list) {
        return list.isEmpty() ? List.of() : items.findByOrderIdInOrderById(list.stream().map(order -> order.id).toList());
    }

    /** Locks the visit and checks it is still open. Call it first in a transaction, before reading anything else. */
    public static TableSession lockOpen(TableSessionRepository sessions, Visit visit) {
        TableSession session = sessions.lock(visit.sessionId()).orElseThrow();
        if (session.closedAt != null) {
            throw Problem.conflict("table_closed", "This table has been closed. Please ask a member of staff.");
        }
        return session;
    }
}
