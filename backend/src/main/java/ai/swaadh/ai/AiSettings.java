package ai.swaadh.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/** Which language model the AI waiter uses. Set under swaadh.ai in application.yml. */
@Validated
@ConfigurationProperties("swaadh.ai")
public record AiSettings(boolean enabled, @Pattern(regexp = "ollama|openai") String provider, @NotBlank String model,
        @NotBlank String baseUrl, String apiKey, @Positive int timeoutSeconds, double temperature,
        @Positive int contextTokens, String visionModel) {

    /** The model that reads menu photos: its own setting when the chat model can't see pictures. */
    public String pictureModel() {
        return visionModel == null || visionModel.isBlank() ? model : visionModel.strip();
    }

    @Override
    public String toString() {
        return "AiSettings[provider=" + provider + ", model=" + model + ", visionModel=" + pictureModel() + ", baseUrl=" + baseUrl + "]";
    }
}
