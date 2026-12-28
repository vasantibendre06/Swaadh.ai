package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** Money received at the table or counter, or given back. Online payment can be added as another method. */
@Entity
public class Payment {
    public enum Kind { PAYMENT, REFUND }
    public enum Method { CASH, CARD, UPI }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long sessionId;
    @Enumerated(EnumType.STRING)
    public Kind kind;
    @Enumerated(EnumType.STRING)
    public Method method;
    public long amountPaise;
    public Instant recordedAt;
    @Enumerated(EnumType.STRING)
    public Role recordedBy;
}
