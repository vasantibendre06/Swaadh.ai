package ai.swaadh.images;

import ai.swaadh.common.Tenant;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;

/** Dish photos. The type is read from the file itself, never trusted from the upload. */
@Service
public class DishImages {
    public static final int MAX_BYTES = 2 * 1024 * 1024;

    public record Image(String contentType, byte[] bytes) {}

    private final JdbcTemplate db;
    private final DishRepository dishes;
    private final LiveUpdates live;

    DishImages(JdbcTemplate db, DishRepository dishes, LiveUpdates live) {
        this.db = db;
        this.dishes = dishes;
        this.live = live;
    }

    @Transactional
    public long put(long dishId, byte[] bytes, String credit) {
        Dish dish = dishes.findById(dishId).filter(d -> d.restaurantId == Tenant.id()).orElseThrow(() -> Problem.notFound("That dish doesn't exist."));
        if (bytes == null || bytes.length == 0) {
            throw Problem.invalid("Choose a photo.");
        }
        if (bytes.length > MAX_BYTES) {
            throw Problem.invalid("That photo is too large. Please use one under 2 MB.");
        }
        String type = typeOf(bytes).orElseThrow(() -> Problem.invalid("Please use a JPEG, PNG or WebP photo."));
        Instant now = Instant.now();
        int updated = db.update("update dish_image set content_type = ?, bytes = ?, updated_at = ? where dish_id = ?",
                type, bytes, Timestamp.from(now), dishId);
        if (updated == 0) {
            db.update("insert into dish_image (dish_id, content_type, bytes, updated_at) values (?, ?, ?, ?)",
                    dishId, type, bytes, Timestamp.from(now));
        }
        dish.imageVersion = now.toEpochMilli();
        String line = credit == null ? "" : credit.strip().replaceAll("\\s+", " ");
        if (line.length() > 300) {
            throw Problem.invalid("Keep the photo credit under 300 characters.");
        }
        dish.imageCredit = line.isEmpty() ? null : line;
        live.changed(LiveUpdates.MENU);
        return dish.imageVersion;
    }

    @Transactional
    public void remove(long dishId) {
        Dish dish = dishes.findById(dishId).filter(d -> d.restaurantId == Tenant.id()).orElseThrow(() -> Problem.notFound("That dish doesn't exist."));
        db.update("delete from dish_image where dish_id = ?", dishId);
        dish.imageVersion = null;
        dish.imageCredit = null;
        live.changed(LiveUpdates.MENU);
    }

    public Optional<Image> get(long dishId) {
        List<Image> found = db.query("select content_type, bytes from dish_image where dish_id = ?",
                (rs, i) -> new Image(rs.getString(1), rs.getBytes(2)), dishId);
        return found.stream().findFirst();
    }

    static Optional<String> typeOf(byte[] b) {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return Optional.of("image/jpeg");
        }
        if (b.length > 8 && Arrays.equals(Arrays.copyOf(b, 8),
                new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'})) {
            return Optional.of("image/png");
        }
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return Optional.of("image/webp");
        }
        return Optional.empty();
    }
}
