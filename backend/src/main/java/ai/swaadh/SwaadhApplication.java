package ai.swaadh;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class SwaadhApplication {
    public static void main(String[] args) {
        // Accept a database address copied straight from Neon or Render (postgresql://user:password@host/db).
        ai.swaadh.config.DatabaseAddress.settings(System.getenv("DATABASE_URL"))
                .ifPresent(settings -> settings.forEach(System::setProperty));
        SpringApplication.run(SwaadhApplication.class, args);
    }
}
