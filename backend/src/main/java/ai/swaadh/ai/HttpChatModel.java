package ai.swaadh.ai;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;

import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Shared HTTP plumbing for model servers. Failures become {@link ChatModel.Unavailable}. */
abstract class HttpChatModel implements ChatModel {
    protected final AiSettings settings;
    protected final JsonMapper json;
    private final RestClient http;
    private final RestClient quick;
    private final RestClient slow;
    private volatile boolean lastReady;
    private volatile Instant checkedAt = Instant.EPOCH;

    HttpChatModel(AiSettings settings, JsonMapper json) {
        this.settings = settings;
        this.json = json;
        this.http = client(Duration.ofSeconds(settings.timeoutSeconds()));
        this.quick = client(Duration.ofSeconds(3));
        this.slow = client(Duration.ofMinutes(6));
    }

    private RestClient client(Duration timeout) {
        HttpClient jdk = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdk);
        factory.setReadTimeout(timeout);
        RestClient.Builder builder = RestClient.builder().baseUrl(settings.baseUrl().replaceAll("/+$", "")).requestFactory(factory);
        if (settings.apiKey() != null && !settings.apiKey().isBlank()) {
            builder.defaultHeader("Authorization", "Bearer " + settings.apiKey().strip());
        }
        return builder.build();
    }

    protected JsonNode post(String path, Object body) {
        return post(http, path, body);
    }

    /** For reading pictures, which takes far longer than a chat reply. */
    protected JsonNode postSlow(String path, Object body) {
        return post(slow, path, body);
    }

    private JsonNode post(RestClient client, String path, Object body) {
        try {
            String reply = client.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(json.writeValueAsString(body))
                    .retrieve().body(String.class);
            return json.readTree(reply);
        } catch (org.springframework.web.client.RestClientResponseException e) {
            // The service answered but refused, e.g. a model that can't read pictures or a used-up daily limit.
            // Its own words say why; they never contain the key.
            String why = e.getResponseBodyAsString();
            throw new Unavailable("The language model refused (" + e.getStatusCode().value() + "): "
                    + (why.length() > 400 ? why.substring(0, 400) : why), e);
        } catch (RestClientException | JacksonException e) {
            lastReady = false;
            throw new Unavailable("The language model did not answer: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean ready() {
        if (!settings.enabled()) {
            return false;
        }
        if (Duration.between(checkedAt, Instant.now()).toSeconds() < 10) {
            return lastReady;
        }
        boolean ready;
        try {
            ready = check(quick);
        } catch (RuntimeException e) {
            ready = false;
        }
        lastReady = ready;
        checkedAt = Instant.now();
        return ready;
    }

    /** Whether the server is up and has the model. */
    protected abstract boolean check(RestClient client);

    protected JsonNode get(RestClient client, String path) {
        return json.readTree(client.get().uri(path).retrieve().body(String.class));
    }
}
