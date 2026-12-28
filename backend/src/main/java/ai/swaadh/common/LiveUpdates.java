package ai.swaadh.common;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Tells open screens that something changed, using Server-Sent Events. A message carries only a
 * topic name, never data: the screen then fetches what it is allowed to see.
 */
@Component
public class LiveUpdates {
    public static final String MENU = "menu";
    public static final String KITCHEN = "kitchen";
    public static final String STAFF = "staff";

    public static String table(long tableId) {
        return "table:" + tableId;
    }

    private final Map<SseEmitter, Set<String>> screens = new ConcurrentHashMap<>();
    private final ExecutorService sender = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "live-updates");
        thread.setDaemon(true);
        return thread;
    });

    /** menu, kitchen and staff mean the current restaurant's, so one restaurant's screens never hear another's. */
    private static String[] scoped(String... topics) {
        String[] out = new String[topics.length];
        for (int i = 0; i < topics.length; i++) {
            out[i] = topics[i].startsWith("table:") ? topics[i] : topics[i] + ":" + Tenant.id();
        }
        return out;
    }

    public SseEmitter subscribe(String... wanted) {
        String[] topics = scoped(wanted);
        SseEmitter screen = new SseEmitter(0L);
        screen.onCompletion(() -> screens.remove(screen));
        screen.onError(e -> screens.remove(screen));
        screens.put(screen, Set.of(topics));
        sender.execute(() -> send(screen, SseEmitter.event().comment("connected")));
        return screen;
    }

    /** Announces changes once they are saved, so a screen never fetches old data. */
    public void changed(String... unscoped) {
        String[] topics = scoped(unscoped);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            announce(topics);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                announce(topics);
            }
        });
    }

    private void announce(String... topics) {
        sender.execute(() -> screens.forEach((screen, wanted) -> {
            for (String topic : topics) {
                if (wanted.contains(topic)) {
                    send(screen, SseEmitter.event().name(topic.substring(0, topic.indexOf(':'))).data("changed"));
                }
            }
        }));
    }

    @Scheduled(fixedRate = 20_000)
    void keepAlive() {
        sender.execute(() -> screens.keySet().forEach(screen -> send(screen, SseEmitter.event().comment("alive"))));
    }

    private void send(SseEmitter screen, SseEmitter.SseEventBuilder event) {
        try {
            screen.send(event);
        } catch (IOException | IllegalStateException e) {
            screens.remove(screen);
        }
    }

    /** Open connections would otherwise keep the app from stopping. */
    @EventListener(ContextClosedEvent.class)
    void close() {
        screens.keySet().forEach(SseEmitter::complete);
        sender.shutdown();
    }
}
