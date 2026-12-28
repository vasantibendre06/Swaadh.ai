package ai.swaadh.waiter;

import ai.swaadh.common.Tenant;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.model.CartItem;
import ai.swaadh.model.CartItemRepository;
import ai.swaadh.model.CustomerOrder;
import ai.swaadh.model.CustomerOrderRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.OrderItem;
import ai.swaadh.model.OrderItemStatus;
import ai.swaadh.model.OrderStatus;
import ai.swaadh.model.Preference;
import ai.swaadh.ordering.Bill;
import ai.swaadh.ordering.Billing;
import ai.swaadh.ordering.MenuService;
import ai.swaadh.ordering.OrderService;
import ai.swaadh.ordering.Visit;

/** Plain-text views of the menu and one table, written for the model to read. Only ever this guest's table. */
@Component
class TableSnapshot {
    record Ordered(String name, int quantity, List<Preference> preferences, String note, boolean cooking) {}

    private final MenuService menu;
    private final DishRepository dishes;
    private final CartItemRepository cart;
    private final CustomerOrderRepository orders;
    private final OrderService orderService;
    private final Billing billing;

    private final ai.swaadh.model.TableSessionRepository sessions;

    /** The cart exactly as the kitchen would get it: its version, the total the server works out, and the lines. */
    record CartSummary(long version, long totalPaise, String text, int lines, String soldOut) {}

    TableSnapshot(MenuService menu, DishRepository dishes, CartItemRepository cart, CustomerOrderRepository orders,
            OrderService orderService, Billing billing, ai.swaadh.model.TableSessionRepository sessions) {
        this.sessions = sessions;
        this.menu = menu;
        this.dishes = dishes;
        this.cart = cart;
        this.orders = orders;
        this.orderService = orderService;
        this.billing = billing;
    }

    /**
     * The whole menu, one dish per line, kept short because small models have little room. Roughly 100 tokens
     * a dish: a menu of 40 or more dishes needs a model with a larger context, or a search step instead.
     */
    String menu() {
        StringBuilder out = new StringBuilder("Each line: [dish_id] name, price, veg or non-veg, spice, minutes, status. "
                + "Then: description. Taste. Ingredients. Allergens. Preferences offered.\n");
        for (MenuService.CategoryView category : menu.menu()) {
            out.append("\n").append(category.name().toUpperCase()).append('\n');
            for (MenuService.DishView d : category.dishes()) {
                out.append('[').append(d.id()).append("] ").append(d.name()).append(", ").append(rupees(d.pricePaise()))
                        .append(", ").append(d.vegetarian() ? "veg" : "non-veg")
                        .append(", ").append(new String[] {"not spicy", "mild", "medium spicy", "hot"}[d.spiceLevel()])
                        .append(", ").append(d.prepMinutes()).append(" min")
                        .append(d.alcohol() ? ", alcohol (ID check)" : "")
                        .append(", ").append(d.available() ? "available" : "SOLD OUT")
                        .append("\n  ").append(d.description()).append(" Taste: ").append(d.taste())
                        .append(" Ingredients: ").append(String.join(", ", d.ingredients()))
                        .append(". Allergens: ").append(d.allergens().isEmpty() ? "none recorded" : String.join(", ", d.allergens()))
                        .append(d.preferences().isEmpty() ? "." : ". Offers: "
                                + d.preferences().stream().map(Enum::name).collect(Collectors.joining(", ")))
                        .append('\n');
            }
        }
        return out.toString();
    }

    /** Dishes the guest named in a message, matched on the full dish name. */
    List<MenuService.DishView> named(String message) {
        String text = message.toLowerCase(java.util.Locale.ROOT);
        return menu.menu().stream().flatMap(c -> c.dishes().stream())
                .filter(d -> text.contains(d.name().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s*\\(.*\\)", "")))
                .toList();
    }

    String availability() {
        return menu.menu().stream().flatMap(c -> c.dishes().stream())
                .map(d -> d.id() + " " + d.name() + ": " + (d.available() ? "available" : "SOLD OUT"))
                .collect(Collectors.joining("\n"));
    }

    @Transactional(readOnly = true)
    String status(Visit visit) {
        StringBuilder out = new StringBuilder();
        List<CartItem> lines = cart.findBySessionIdOrderById(visit.sessionId());
        Map<Long, Dish> byId = orderService.dishesFor(lines);
        out.append("CART (not sent to the kitchen yet):\n");
        if (lines.isEmpty()) {
            out.append("  empty\n");
        }
        for (CartItem line : lines) {
            out.append("  cart_line_id ").append(line.id).append(": ").append(line.quantity).append(" × ")
                    .append(byId.get(line.dishId).name).append(extras(line.preferences, line.note)).append('\n');
        }
        if (!lines.isEmpty()) {
            out.append("  Cart total with tax: ").append(rupees(orderService.cartBill(lines, byId).totalPaise())).append('\n');
        }
        List<CustomerOrder> placed = orders.findBySessionIdOrderById(visit.sessionId());
        List<OrderItem> items = orderService.itemsOf(placed);
        out.append("ORDERS SENT TO THE KITCHEN:\n");
        if (placed.isEmpty()) {
            out.append("  none yet\n");
        }
        Instant now = Instant.now();
        for (CustomerOrder order : placed) {
            out.append("  Order ").append(order.id).append(": ").append(switch (order.status) {
                case NEW -> "waiting for the kitchen to start";
                case COOKING -> order.dueAt.isAfter(now)
                        ? "cooking, about " + Math.max(1, Duration.between(now, order.dueAt).toMinutes() + 1) + " min left"
                        : "cooking, running late";
                case READY -> "ready, on its way to the table";
                case SERVED -> "served";
                case CANCELLED -> "cancelled";
            }).append('\n');
            for (OrderItem item : items) {
                if (item.orderId == order.id) {
                    out.append("    order_item_id ").append(item.id).append(": ").append(item.quantity).append(" × ")
                            .append(item.dishName).append(extras(item.preferences, item.note))
                            .append(item.status == OrderItemStatus.CANCELLED ? " (cancelled)"
                                    : item.status == OrderItemStatus.RETURNED ? " (returned, off the bill)" : "")
                            .append(item.unitPricePaise == 0 && item.status == OrderItemStatus.ACTIVE ? " (free remake)" : "")
                            .append('\n');
                }
            }
        }
        Billing.Account account = billing.account(visit.sessionId());
        Bill bill = account.bill();
        out.append("BILL: items ").append(rupees(bill.subtotalPaise())).append(", tax ").append(rupees(bill.taxPaise()))
                .append(", total ").append(rupees(bill.totalPaise())).append(", paid ").append(rupees(account.paidPaise()))
                .append(", still to pay ").append(rupees(Math.max(0, account.duePaise()))).append('\n');
        return out.toString();
    }

    /** Every amount the waiter may mention: each price up to 20 times, and this table's totals. */
    @Transactional(readOnly = true)
    Set<Long> allowedAmounts(Visit visit) {
        Set<Long> allowed = new HashSet<>();
        for (Dish dish : dishes.findByRestaurantId(Tenant.id())) {
            for (int n = 1; n <= 20; n++) {
                allowed.add(dish.pricePaise * n);
            }
        }
        List<CartItem> lines = cart.findBySessionIdOrderById(visit.sessionId());
        Bill cartBill = orderService.cartBill(lines, orderService.dishesFor(lines));
        Billing.Account account = billing.account(visit.sessionId());
        for (Bill bill : List.of(cartBill, account.bill())) {
            allowed.addAll(List.of(bill.subtotalPaise(), bill.taxPaise(), bill.totalPaise()));
        }
        allowed.addAll(List.of(account.paidPaise(), Math.abs(account.duePaise()), 0L));
        return allowed;
    }

    @Transactional(readOnly = true)
    CartSummary cartSummary(Visit visit) {
        long version = sessions.findById(visit.sessionId()).orElseThrow().cartVersion;
        List<CartItem> lines = cart.findBySessionIdOrderById(visit.sessionId());
        Map<Long, Dish> byId = orderService.dishesFor(lines);
        StringBuilder text = new StringBuilder();
        for (CartItem line : lines) {
            Dish dish = byId.get(line.dishId);
            text.append(line.quantity).append(" × ").append(dish.name).append(extras(line.preferences, line.note))
                    .append(", ").append(rupees(dish.pricePaise * line.quantity)).append('\n');
        }
        long total = lines.isEmpty() ? 0 : orderService.cartBill(lines, byId).totalPaise();
        String soldOut = lines.stream().map(line -> byId.get(line.dishId)).filter(dish -> !dish.available)
                .map(dish -> dish.name).distinct().collect(Collectors.joining(", "));
        return new CartSummary(version, total, text.toString(), lines.size(), soldOut);
    }

    record LineNow(List<Preference> preferences, String note) {}

    LineNow lineNow(Visit visit, long lineId) {
        CartItem line = cart.findByIdAndSessionId(lineId, visit.sessionId()).orElseThrow();
        return new LineNow(line.preferences, line.note);
    }

    /** This table's cart line for a dish, if there is one. */
    Long cartLineFor(Visit visit, long dishId) {
        return cart.findBySessionIdOrderById(visit.sessionId()).stream().filter(line -> line.dishId == dishId)
                .map(line -> line.id).findFirst().orElse(null);
    }

    long cartLineDishId(Visit visit, long lineId) {
        return cart.findByIdAndSessionId(lineId, visit.sessionId()).orElseThrow().dishId;
    }

    String cartLineName(Visit visit, long lineId) {
        return cart.findByIdAndSessionId(lineId, visit.sessionId())
                .flatMap(line -> dishes.findById(line.dishId)).map(dish -> dish.name).orElse(null);
    }

    @Transactional(readOnly = true)
    Ordered orderedItem(Visit visit, long itemId) {
        List<CustomerOrder> mine = orders.findBySessionIdOrderById(visit.sessionId());
        List<OrderItem> items = orderService.itemsOf(mine);
        return items.stream().filter(item -> item.id == itemId).findFirst()
                .map(item -> new Ordered(item.dishName, item.quantity, item.preferences, item.note,
                        mine.stream().anyMatch(o -> o.id == item.orderId && o.status != OrderStatus.NEW)))
                .orElse(null);
    }

    private static String extras(List<Preference> preferences, String note) {
        String text = preferences.stream().map(WaiterTools::label).collect(Collectors.joining(", "));
        if (!note.isEmpty()) {
            text = text.isEmpty() ? note : text + ", " + note;
        }
        return text.isEmpty() ? "" : " (" + text + ")";
    }

    static String rupees(long paise) {
        return paise % 100 == 0 ? "₹" + paise / 100 : "₹" + String.format("%d.%02d", paise / 100, paise % 100);
    }
}
