package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** The person who runs a restaurant. Signs in with email and password. */
@Entity
public class OwnerAccount {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long restaurantId;
    public String name;
    public String email;
    public String passwordHash;
    public Instant createdAt;
}
