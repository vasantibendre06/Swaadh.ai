package ai.swaadh.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.databind.json.JsonMapper;

@Configuration
class ChatModelConfig {
    @Bean
    @ConditionalOnMissingBean
    ChatModel chatModel(AiSettings settings, JsonMapper json) {
        return settings.provider().equals("openai") ? new OpenAiCompatibleChatModel(settings, json)
                : new OllamaChatModel(settings, json);
    }
}
