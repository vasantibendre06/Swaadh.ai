package ai.swaadh.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

/**
 * Hosts such as Neon, Render and Supabase show a database address like postgresql://user:password@host/db?sslmode=require.
 * Java needs jdbc:postgresql://host/db with the user and password apart, so that form is turned into this one.
 */
public final class DatabaseAddress {
    private DatabaseAddress() {}

    /** The Spring settings for the given address, or nothing when it is already a jdbc: address or not set. */
    public static Optional<Map<String, String>> settings(String address) {
        if (address == null) return Optional.empty();
        String raw = address.strip();
        if (!raw.startsWith("postgres://") && !raw.startsWith("postgresql://")) return Optional.empty();
        URI uri = URI.create(raw);
        if (uri.getHost() == null) throw new IllegalArgumentException("DATABASE_URL has no host name");
        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getHost());
        if (uri.getPort() > 0) jdbc.append(':').append(uri.getPort());
        jdbc.append(uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/postgres" : uri.getRawPath());
        String query = uri.getRawQuery();
        if (query == null || !query.contains("sslmode=")) query = (query == null || query.isEmpty() ? "" : query + "&") + "sslmode=require";
        jdbc.append('?').append(query);
        Map<String, String> settings = new java.util.LinkedHashMap<>();
        settings.put("spring.datasource.url", jdbc.toString());
        String userInfo = uri.getRawUserInfo();
        if (userInfo != null && !userInfo.isEmpty()) {
            int colon = userInfo.indexOf(':');
            settings.put("spring.datasource.username", decode(colon < 0 ? userInfo : userInfo.substring(0, colon)));
            if (colon >= 0) settings.put("spring.datasource.password", decode(userInfo.substring(colon + 1)));
        }
        return Optional.of(settings);
    }

    private static String decode(String part) {
        return URLDecoder.decode(part.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
}
