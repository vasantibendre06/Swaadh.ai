package ai.swaadh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ai.swaadh.config.DatabaseAddress;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DatabaseAddressTest {
    @Test
    void aNeonAddressBecomesAJavaOne() {
        Map<String, String> s = DatabaseAddress.settings(
                "postgresql://neondb_owner:p%40ss@ep-cool-1.ap-southeast-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require").orElseThrow();
        assertEquals("jdbc:postgresql://ep-cool-1.ap-southeast-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require",
                s.get("spring.datasource.url"));
        assertEquals("neondb_owner", s.get("spring.datasource.username"));
        assertEquals("p@ss", s.get("spring.datasource.password"));
    }

    @Test
    void aPortIsKeptAndSslIsAddedWhenMissing() {
        Map<String, String> s = DatabaseAddress.settings("postgres://u:pw@db.example.com:6543/swaadh").orElseThrow();
        assertEquals("jdbc:postgresql://db.example.com:6543/swaadh?sslmode=require", s.get("spring.datasource.url"));
    }

    @Test
    void javaAddressesAndNoAddressAreLeftAlone() {
        assertTrue(DatabaseAddress.settings("jdbc:postgresql://host/db").isEmpty());
        assertTrue(DatabaseAddress.settings(null).isEmpty());
    }
}
