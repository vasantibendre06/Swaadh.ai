package ai.swaadh.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A table in the restaurant, with the secret code in its QR sticker. */
@Entity
public class DiningTable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long restaurantId;
    @Column(name = "table_number")
    public int number;
    public String qrToken;
}
