package ai.swaadh.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PictureSettingsTest {
    private static AiSettings with(String vision) {
        return new AiSettings(true, "openai", "openai/gpt-oss-120b", "https://example.test/v1", "", 30, 0.2, 8192, vision);
    }

    @Test
    void menuPhotosUseTheirOwnModelWhenOneIsSet() {
        assertEquals("qwen/qwen3.8-27b", with(" qwen/qwen3.8-27b ").pictureModel());
        assertEquals("openai/gpt-oss-120b", with("").pictureModel());
        assertEquals("openai/gpt-oss-120b", with(null).pictureModel());
    }

    @Test
    void photosAreLabelledWithTheirRealType() {
        assertEquals("image/png", OpenAiCompatibleChatModel.pictureType(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0}));
        assertEquals("image/webp", OpenAiCompatibleChatModel.pictureType("RIFF0000WEBPVP8 ".getBytes()));
        assertEquals("image/jpeg", OpenAiCompatibleChatModel.pictureType(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}));
    }
}
