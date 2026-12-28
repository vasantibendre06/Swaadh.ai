package ai.swaadh.ai;

import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * A language model that can call tools. The ordering code only talks to this interface,
 * so moving from a local model to a hosted one is a change of settings.
 */
public interface ChatModel {
    enum Role { SYSTEM, USER, ASSISTANT, TOOL }

    record Message(Role role, String content, List<ToolCall> toolCalls, String toolCallId, String toolName) {
        public static Message system(String text) {
            return new Message(Role.SYSTEM, text, List.of(), null, null);
        }

        public static Message user(String text) {
            return new Message(Role.USER, text, List.of(), null, null);
        }

        public static Message assistant(String text, List<ToolCall> calls) {
            return new Message(Role.ASSISTANT, text == null ? "" : text, calls, null, null);
        }

        public static Message toolResult(ToolCall call, String result) {
            return new Message(Role.TOOL, result, List.of(), call.id(), call.name());
        }
    }

    record ToolCall(String id, String name, JsonNode arguments) {}

    /** parameters is a JSON Schema object. */
    record Tool(String name, String description, Map<String, Object> parameters) {}

    record Reply(String content, List<ToolCall> toolCalls) {}

    /** Thrown when the model is switched off, missing, too slow or broken. */
    class Unavailable extends RuntimeException {
        public Unavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    Reply chat(List<Message> messages, List<Tool> tools);

    /**
     * Reads a picture, such as a photo of a printed menu, and answers with JSON as the instructions describe.
     * Slow: a small local model can take a few minutes for a full page.
     */
    default String readPicture(String instructions, byte[] picture) {
        throw new Unavailable("This model can't read pictures.", null);
    }

    /** True if the model can answer now. Quick, and safe to call often. */
    boolean ready();
}
