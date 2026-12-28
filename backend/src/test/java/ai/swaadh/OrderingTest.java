package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class OrderingTest extends AppTest {

    @Test
    void sampleMenuIsLoaded() {
        JsonNode menu = new GuestPhone(1).get("/api/tables/" + qr(1) + "/menu").body();
        assertThat(menu.size()).isEqualTo(6);
        assertThat(count("dish")).isEqualTo(17);
        assertThat(count("dining_table")).isEqualTo(8);
    }

    @Test
    void theCartIsSharedAndReachesTheKitchenOnlyWhenPlaced() {
        openTable(1);
        GuestPhone asha = new GuestPhone(1).join();
        GuestPhone ravi = new GuestPhone(1).join();
        asha.add("Garlic Naan", 2);
        ravi.add("Butter Chicken", 1, "\"LESS_OIL\"", "extra gravy");

        JsonNode cart = asha.state().get("cart");
        assertThat(cart.get("lines").size()).isEqualTo(2);
        assertThat(cart.get("lines").get(1).get("addedBy").asInt()).isEqualTo(2);

        Client kitchen = signedIn("kitchen", "1111");
        assertThat(kitchen.get("/api/kitchen/board").body().get("tickets").size()).isZero();

        assertThat(ravi.place().status()).isEqualTo(200);
        JsonNode ticket = kitchen.get("/api/kitchen/board").body().get("tickets").get(0);
        assertThat(ticket.get("table").asInt()).isEqualTo(1);
        assertThat(ticket.get("items").get(1).get("preferences").get(0).asString()).isEqualTo("LESS_OIL");
        assertThat(ticket.get("items").get(1).get("note").asString()).isEqualTo("extra gravy");
        assertThat(asha.state().get("cart").get("lines").size()).isZero();
        assertThat(asha.state().get("orders").size()).isEqualTo(1);
    }

    @Test
    void theBillAddsTaxAndKeepsThePriceOrderedAt() {
        openTable(1);
        GuestPhone guest = new GuestPhone(1).join();
        guest.add("Garlic Naan", 2);
        guest.add("Butter Chicken", 1);
        guest.place();
        db.update("update dish set price_paise = 99900 where name = 'Butter Chicken'");

        JsonNode bill = guest.state().get("bill");
        assertThat(bill.get("subtotalPaise").asLong()).isEqualTo(58_000);
        assertThat(bill.get("taxPaise").asLong()).isEqualTo(2_900);
        assertThat(bill.get("totalPaise").asLong()).isEqualTo(60_900);
    }

    @Test
    void manyTapsOnPlaceOrderCreateOneOrder() throws Exception {
        openTable(1);
        List<GuestPhone> phones = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            phones.add(new GuestPhone(1).join());
        }
        phones.get(0).add("Garlic Naan", 2);
        JsonNode cart = phones.get(0).state().get("cart");
        long version = cart.get("version").asLong();
        long total = cart.get("bill").get("totalPaise").asLong();

        ExecutorService pool = Executors.newFixedThreadPool(phones.size());
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Reply>> replies = new ArrayList<>();
        for (GuestPhone phone : phones) {
            replies.add(pool.submit(() -> {
                go.await();
                return phone.place(version, total);
            }));
        }
        go.countDown();
        List<Long> orderIds = new ArrayList<>();
        for (Future<Reply> reply : replies) {
            assertThat(reply.get().status()).isEqualTo(200);
            orderIds.add(reply.get().body().get("orderId").asLong());
        }
        pool.shutdown();

        assertThat(orderIds.stream().distinct().count()).isEqualTo(1);
        assertThat(count("customer_order")).isEqualTo(1);
        assertThat(db.queryForObject("select sum(quantity) from order_item", Integer.class)).isEqualTo(2);
    }

    @Test
    void twoPeopleAddingAtOnceLoseNothing() throws Exception {
        openTable(1);
        List<GuestPhone> phones = List.of(new GuestPhone(1).join(), new GuestPhone(1).join());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<?>> work = new ArrayList<>();
        for (GuestPhone phone : phones) {
            work.add(pool.submit(() -> {
                for (int i = 0; i < 10; i++) {
                    assertThat(phone.add("Tandoori Roti", 1).status()).isEqualTo(200);
                }
            }));
        }
        for (Future<?> done : work) {
            done.get();
        }
        pool.shutdown();
        assertThat(db.queryForObject("select sum(quantity) from cart_item", Integer.class)).isEqualTo(20);
    }

    @Test
    void anOldCartOrPriceIsNotOrdered() {
        openTable(1);
        GuestPhone guest = new GuestPhone(1).join();
        guest.add("Butter Chicken", 1);
        JsonNode seen = guest.state().get("cart");
        long version = seen.get("version").asLong();
        long total = seen.get("bill").get("totalPaise").asLong();

        db.update("update dish set price_paise = 50000 where name = 'Butter Chicken'");
        assertThat(guest.place(version, total).code()).isEqualTo("price_changed");
        new GuestPhone(1).join().add("Garlic Naan", 1);
        assertThat(guest.place(version, total).code()).isEqualTo("cart_changed");
        assertThat(count("customer_order")).isZero();
    }

    @Test
    void soldOutDishesCannotBeAddedOrOrdered() {
        openTable(1);
        GuestPhone guest = new GuestPhone(1).join();
        guest.add("Butter Chicken", 1);
        db.update("update dish set available = false where name = 'Butter Chicken'");
        assertThat(guest.add("Butter Chicken", 1).code()).isEqualTo("sold_out");
        assertThat(guest.place().code()).isEqualTo("sold_out");
        assertThat(count("customer_order")).isZero();
    }

    @Test
    void badCartInputIsRefused() {
        openTable(1);
        GuestPhone guest = new GuestPhone(1).join();
        assertThat(guest.place().code()).isEqualTo("cart_empty");
        assertThat(guest.add("Garlic Naan", 0).status()).isEqualTo(400);
        assertThat(guest.add("Garlic Naan", -3).status()).isEqualTo(400);
        assertThat(guest.add("Garlic Naan", 21).status()).isEqualTo(400);
        assertThat(guest.add("Garlic Naan", 1, "\"NO_ICE\"", "").status()).isEqualTo(400);
        assertThat(guest.add("Garlic Naan", 1, "\"FREE\"", "").status()).isEqualTo(400);
        assertThat(guest.add("Garlic Naan", 1, "", "x".repeat(201)).status()).isEqualTo(400);
        assertThat(count("cart_item")).isZero();
    }
}
