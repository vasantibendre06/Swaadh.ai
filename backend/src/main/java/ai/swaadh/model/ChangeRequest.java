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

/** A change or cancellation that the kitchen has to approve. Holds how the dish should be if accepted. */
@Entity
public class ChangeRequest {
    public enum Kind { CHANGE, CANCEL }
    public enum Status { PENDING, ACCEPTED, DECLINED,
        /** Still waiting when the dish was served, so it no longer applies. */
        EXPIRED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long orderItemId;
    /** Same as orderItemId while pending, empty once decided. The database allows each value once. */
    public Long openItemId;
    public long guestId;
    @Enumerated(EnumType.STRING)
    public Kind kind;
    public int quantity;
    @Convert(converter = PreferenceList.class)
    public List<Preference> preferences;
    public String note;
    @Enumerated(EnumType.STRING)
    public Status status;
    public Instant createdAt;
    public Instant decidedAt;
}
