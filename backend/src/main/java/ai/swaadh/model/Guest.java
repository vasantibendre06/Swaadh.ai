package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** One phone that joined a visit. */
@Entity
public class Guest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long sessionId;
    @Column(name = "guest_number")
    public int number;
    public String tokenHash;
    public Instant joinedAt;
}
