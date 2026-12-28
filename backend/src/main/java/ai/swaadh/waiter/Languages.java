package ai.swaadh.waiter;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** The languages a guest can pick for the waiter. Only these codes reach the model's instructions. */
final class Languages {
    private Languages() {}

    static final Map<String, String> NAMES = new LinkedHashMap<>();
    static {
        NAMES.put("en-IN", "English");
        NAMES.put("hi-IN", "Hindi (in Devanagari script)");
        NAMES.put("mr-IN", "Marathi (in Devanagari script)");
        NAMES.put("gu-IN", "Gujarati (in Gujarati script)");
        NAMES.put("te-IN", "Telugu (in Telugu script)");
        NAMES.put("ta-IN", "Tamil (in Tamil script)");
        NAMES.put("kn-IN", "Kannada (in Kannada script)");
        NAMES.put("ml-IN", "Malayalam (in Malayalam script)");
        NAMES.put("bn-IN", "Bengali (in Bengali script)");
        NAMES.put("pa-IN", "Punjabi (in Gurmukhi script)");
        NAMES.put("ur-IN", "Urdu");
        NAMES.put("fr-FR", "French");
        NAMES.put("de-DE", "German");
        NAMES.put("es-ES", "Spanish");
        NAMES.put("it-IT", "Italian");
        NAMES.put("ar-SA", "Arabic");
        NAMES.put("zh-CN", "Simplified Chinese");
        NAMES.put("ja-JP", "Japanese");
        NAMES.put("ru-RU", "Russian");
    }

    static Optional<String> name(String code) {
        return Optional.ofNullable(code == null ? null : NAMES.get(code));
    }
}
