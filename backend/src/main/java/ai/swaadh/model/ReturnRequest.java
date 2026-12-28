package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A guest's problem with a dish after it was served. Staff decide. */
@Entity
public class ReturnRequest {
    /** RETURN takes it off the bill, REMAKE cooks it again for free, EXCHANGE swaps it for another dish. */
    public enum Kind { RETURN, REMAKE, EXCHANGE }
    public enum Status { OPEN, APPROVED, DECLINED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long sessionId;
    public long orderItemId;
    public Long openItemId;
    public long guestId;
    @Enumerated(EnumType.STRING)
    public Kind kind;
    public int quantity;
    public Long exchangeDishId;
    public String reason;
    @Enumerated(EnumType.STRING)
    public Status status;
    public String reply;
    public Instant createdAt;
    public Instant decidedAt;
    @Enumerated(EnumType.STRING)
    public Role decidedBy;
    public Long newOrderId;
    public long valuePaise;
}
