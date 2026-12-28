package ai.swaadh;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/** Dish photos: the owner uploads them, everyone sees them, nothing but real photos is accepted. */
class ImageTest extends AppTest {
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

    JsonNode dishOnMenu(String name) {
        for (JsonNode category : new Client().get("/api/tables/" + qr(1) + "/menu").body()) {
            for (JsonNode dish : category.get("dishes")) {
                if (dish.get("name").asString().equals(name)) {
                    return dish;
                }
            }
        }
        throw new AssertionError(name);
    }

    @Test
    void theOwnerAddsAPhotoThatEveryoneCanSeeAndPhonesCanKeep() {
        Client owner = signedIn("staff", "9999");
        long id = dish("Butter Chicken");
        HttpResponse<byte[]> saved = owner.sendBytes("PUT", "/api/staff/owner/dishes/" + id + "/image", "image/png", PNG);
        assertThat(saved.statusCode()).isEqualTo(200);
        long version = dishOnMenu("Butter Chicken").get("imageVersion").asLong();
        assertThat(version).isPositive();

        HttpResponse<byte[]> photo = new Client().sendBytes("GET", "/api/dishes/" + id + "/image?v=" + version, null, null);
        assertThat(photo.statusCode()).isEqualTo(200);
        assertThat(photo.body()).isEqualTo(PNG);
        assertThat(photo.headers().firstValue("Content-Type").orElse("")).isEqualTo("image/png");
        assertThat(photo.headers().allValues("Cache-Control")).hasSize(1);
        assertThat(photo.headers().firstValue("Cache-Control").orElse("")).contains("max-age").doesNotContain("no-store");
        assertThat(photo.headers().firstValue("X-Content-Type-Options").orElse("")).isEqualTo("nosniff");

        assertThat(dishOnMenu("Butter Chicken").get("imageCredit").isNull()).as("the owner's own photo").isTrue();

        String credit = java.net.URLEncoder.encode("A. Cook, CC BY-SA 4.0, via Wikimedia Commons", java.nio.charset.StandardCharsets.UTF_8);
        owner.sendBytes("PUT", "/api/staff/owner/dishes/" + id + "/image?credit=" + credit, "image/png", PNG);
        assertThat(dishOnMenu("Butter Chicken").get("imageCredit").asString()).isEqualTo("A. Cook, CC BY-SA 4.0, via Wikimedia Commons");

        assertThat(owner.sendBytes("DELETE", "/api/staff/owner/dishes/" + id + "/image", null, null).statusCode()).isEqualTo(200);
        assertThat(dishOnMenu("Butter Chicken").get("imageVersion").isNull()).isTrue();
        assertThat(dishOnMenu("Butter Chicken").get("imageCredit").isNull()).isTrue();
        assertThat(new Client().sendBytes("GET", "/api/dishes/" + id + "/image", null, null).statusCode()).isEqualTo(404);
    }

    @Test
    void onlyRealPhotosUnderTwoMegabytesAreAccepted() {
        Client owner = signedIn("staff", "9999");
        String path = "/api/staff/owner/dishes/" + dish("Butter Chicken") + "/image";
        byte[] script = "<script>alert(1)</script>".getBytes();
        assertThat(owner.sendBytes("PUT", path, "image/jpeg", script).statusCode()).as("not really a JPEG").isEqualTo(400);
        assertThat(owner.sendBytes("PUT", path, "text/html", script).statusCode()).isEqualTo(415);
        byte[] huge = Arrays.copyOf(PNG, 2 * 1024 * 1024 + 1);
        assertThat(owner.sendBytes("PUT", path, "image/png", huge).statusCode()).isEqualTo(400);
        assertThat(count("dish_image")).isZero();
    }

    @Test
    void onlyTheOwnerCanChangePhotos() {
        String path = "/api/staff/owner/dishes/" + dish("Butter Chicken") + "/image";
        assertThat(signedIn("staff", "2222").sendBytes("PUT", path, "image/png", PNG).statusCode()).isEqualTo(403);
        assertThat(signedIn("kitchen", "1111").sendBytes("PUT", path, "image/png", PNG).statusCode()).isIn(401, 403);
        assertThat(new Client().sendBytes("PUT", path, "image/png", PNG).statusCode()).isEqualTo(401);
        assertThat(count("dish_image")).isZero();
    }
}
