package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

@Entity
public class Complaint {
    public enum Status { OPEN, RESOLVED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long sessionId;
    public long guestId;
    public String text;
    @Enumerated(EnumType.STRING)
    public Status status;
    public String reply;
    public Instant createdAt;
    public Instant resolvedAt;
}
