package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A signed-in kitchen or staff device. */
@Entity
public class SignIn {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public String tokenHash;
    @Enumerated(EnumType.STRING)
    public Role role;
    public Instant expiresAt;
    public long restaurantId;
    /** Set when the owner signed in with their account rather than a PIN. */
    public Long accountId;
}
