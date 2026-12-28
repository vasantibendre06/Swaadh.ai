package ai.swaadh.model;

import java.time.Instant;
import java.util.List;

import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** One message in a guest's chat with the AI waiter. actions lists what the waiter actually did. */
@Entity
public class ChatEntry {
    public enum Role { GUEST, WAITER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long sessionId;
    public long guestId;
    @Enumerated(EnumType.STRING)
    public Role role;
    public String content;
    @Convert(converter = TextList.class)
    public List<String> actions;
    public Instant createdAt;
}
