package ai.swaadh.common;

import java.util.Optional;

/**
 * The restaurant the current request belongs to: the one a staff or kitchen device signed in to, or the one whose
 * table a guest scanned. Set before any controller runs and cleared when the request ends.
 */
public final class Tenant {
    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();

    private Tenant() {}

    public static long id() {
        Long id = CURRENT.get();
        if (id == null) {
            throw new IllegalStateException("No restaurant for this request");
        }
        return id;
    }

    public static Optional<Long> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static void set(long restaurantId) {
        CURRENT.set(restaurantId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Runs work for one restaurant outside a web request, such as loading sample data at start-up. */
    public static <T> T as(long restaurantId, java.util.function.Supplier<T> work) {
        Long before = CURRENT.get();
        CURRENT.set(restaurantId);
        try {
            return work.get();
        } finally {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        }
    }
}
