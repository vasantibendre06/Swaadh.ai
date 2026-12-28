package ai.swaadh.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Any service with an OpenAI-style chat completions API: most hosted model providers, and also
 * Ollama itself at http://localhost:11434/v1. The base URL should end before /chat/completions.
 */
class OpenAiCompatibleChatModel extends HttpChatModel {

    OpenAiCompatibleChatModel(AiSettings settings, JsonMapper json) {
        super(settings, json);
    }

    @Override
    public Reply chat(List<Message> messages, List<Tool> tools) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.model());
        body.put("messages", messages.stream().map(this::message).toList());
        body.put("tools", tools.stream().map(tool -> Map.of("type", "function", "function",
                Map.of("name", tool.name(), "description", tool.description(), "parameters", tool.parameters()))).toList());
        body.put("temperature", settings.temperature());
        JsonNode message = post("/chat/completions", body).path("choices").path(0).path("message");
        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode call : message.path("tool_calls")) {
            String arguments = call.path("function").path("arguments").asString("{}");
            calls.add(new ToolCall(call.path("id").asString(), call.path("function").path("name").asString(),
                    json.readTree(arguments.isBlank() ? "{}" : arguments)));
        }
        return new Reply(message.path("content").asString(""), calls);
    }

    @Override
    public String readPicture(String instructions, byte[] picture) {
        String image = "data:" + pictureType(picture) + ";base64," + java.util.Base64.getEncoder().encodeToString(picture);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.pictureModel());
        body.put("messages", List.of(Map.of("role", "user", "content", List.of(
                Map.of("type", "text", "text", instructions),
                Map.of("type", "image_url", "image_url", Map.of("url", image))))));
        body.put("temperature", 0);
        body.put("response_format", Map.of("type", "json_object"));
        return postSlow("/chat/completions", body).path("choices").path(0).path("message").path("content").asString("");
    }

    /** Phones send JPEG; screenshots are PNG; some phones send WebP. Hosted models check the label. */
    static String pictureType(byte[] b) {
        if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return "image/jpeg";
    }

    private Map<String, Object> message(Message m) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("role", m.role().name().toLowerCase());
        out.put("content", m.content());
        if (!m.toolCalls().isEmpty()) {
            out.put("tool_calls", m.toolCalls().stream().map(call -> Map.of("id", call.id(), "type", "function", "function",
                    Map.of("name", call.name(), "arguments", json.writeValueAsString(call.arguments())))).toList());
        }
        if (m.role() == Role.TOOL) {
            out.put("tool_call_id", m.toolCallId());
        }
        return out;
    }

    @Override
    protected boolean check(RestClient client) {
        return get(client, "/models").has("data");
    }
}
