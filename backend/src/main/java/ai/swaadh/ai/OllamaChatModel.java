package ai.swaadh.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A model running on this computer in Ollama, through its own API. Free and private. */
class OllamaChatModel extends HttpChatModel {

    OllamaChatModel(AiSettings settings, JsonMapper json) {
        super(settings, json);
    }

    @Override
    public Reply chat(List<Message> messages, List<Tool> tools) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.model());
        body.put("messages", messages.stream().map(this::message).toList());
        body.put("tools", tools.stream().map(tool -> Map.of("type", "function", "function",
                Map.of("name", tool.name(), "description", tool.description(), "parameters", tool.parameters()))).toList());
        body.put("stream", false);
        // Thinking out loud makes small models much slower and doesn't help short waiter replies.
        body.put("think", false);
        // Unload after 10 idle minutes to give the memory back.
        body.put("keep_alive", "10m");
        body.put("options", Map.of("temperature", settings.temperature(), "num_ctx", settings.contextTokens()));
        JsonNode message = post("/api/chat", body).path("message");
        List<ToolCall> calls = new ArrayList<>();
        int index = 0;
        for (JsonNode call : message.path("tool_calls")) {
            JsonNode function = call.path("function");
            JsonNode arguments = function.path("arguments");
            if (arguments.isString()) {
                arguments = json.readTree(arguments.asString());
            }
            calls.add(new ToolCall("call_" + index++, function.path("name").asString(), arguments));
        }
        return new Reply(message.path("content").asString(""), calls);
    }

    @Override
    public String readPicture(String instructions, byte[] picture) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", settings.pictureModel());
        body.put("messages", List.of(Map.of("role", "user", "content", instructions,
                "images", List.of(java.util.Base64.getEncoder().encodeToString(picture)))));
        body.put("stream", false);
        body.put("think", false);
        body.put("format", "json");
        body.put("keep_alive", "10m");
        body.put("options", Map.of("temperature", 0, "num_ctx", settings.contextTokens()));
        return postSlow("/api/chat", body).path("message").path("content").asString("");
    }

    private Map<String, Object> message(Message m) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("role", m.role().name().toLowerCase());
        out.put("content", m.content());
        if (!m.toolCalls().isEmpty()) {
            out.put("tool_calls", m.toolCalls().stream()
                    .map(call -> Map.of("function", Map.of("name", call.name(), "arguments", call.arguments()))).toList());
        }
        if (m.role() == Role.TOOL) {
            out.put("tool_name", m.toolName());
        }
        return out;
    }

    @Override
    protected boolean check(RestClient client) {
        String wanted = settings.model().contains(":") ? settings.model() : settings.model() + ":latest";
        for (JsonNode model : get(client, "/api/tags").path("models")) {
            if (model.path("name").asString().equals(wanted)) {
                return true;
            }
        }
        return false;
    }
}
