package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A restaurant or cafe using Swaadh. */
@Entity
public class Restaurant {
    public enum Kind { RESTAURANT, CAFE, BAR, BAKERY, FOOD_COURT, CLOUD_KITCHEN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public String code;
    public String name;
    @Enumerated(EnumType.STRING)
    public Kind kind;
    public String area;
    public String city;
    public int taxBasisPoints;
    public String kitchenPinHash;
    public String staffPinHash;
    public Instant createdAt;
}
