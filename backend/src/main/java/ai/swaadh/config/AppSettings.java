package ai.swaadh.config;

import java.math.BigDecimal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Everything under "swaadh" in application.yml. */
@Validated
@ConfigurationProperties("swaadh")
public record AppSettings(
        @NotBlank String restaurantName,
        @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal taxPercent,
        String publicUrl,
        @NotNull Resource sampleData,
        /** Where "today" starts and ends in the owner's figures. */
        @NotNull java.time.ZoneId timeZone,
        /** The PINs given to the first restaurant when it is created from the sample data or an older database. */
        @NotNull @Valid Pins pins) {

    public record Pins(
            @Pattern(regexp = "\\d{4,8}", message = "must be 4 to 8 digits") @NotNull String kitchen,
            @Pattern(regexp = "\\d{4,8}", message = "must be 4 to 8 digits") @NotNull String staff) {

        @Override
        public String toString() {
            return "Pins[hidden]";
        }
    }

    public int taxBasisPoints() {
        return taxPercent.movePointRight(2).intValueExact();
    }
}
