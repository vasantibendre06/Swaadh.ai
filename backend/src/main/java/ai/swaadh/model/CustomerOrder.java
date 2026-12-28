package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** An order sent to the kitchen. */
@Entity
public class CustomerOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long sessionId;
    public long guestId;
    public long cartVersion;
    @Enumerated(EnumType.STRING)
    public OrderStatus status;
    public Instant placedAt;
    public Instant startedAt;
    public Instant dueAt;
    public Instant readyAt;
    public Instant servedAt;
    public boolean idChecked;
    /** REMAKE or EXCHANGE when staff made this order after a problem with a served dish. */
    @Enumerated(EnumType.STRING)
    public ReturnRequest.Kind reason;
}
