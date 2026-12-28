package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A guest asking for water, a refill, a person or the bill. */
@Entity
public class ServiceRequest {
    public enum Kind { WATER, REFILL, CALL_STAFF, BILL }
    public enum Status { OPEN, ON_THE_WAY, DONE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long sessionId;
    public long guestId;
    @Enumerated(EnumType.STRING)
    public Kind kind;
    @Enumerated(EnumType.STRING)
    public Status status;
    /** Why it was asked, for example the guest's allergy question. */
    public String note;
    public String reply;
    public Instant createdAt;
    public Instant acknowledgedAt;
    public Instant doneAt;
}
