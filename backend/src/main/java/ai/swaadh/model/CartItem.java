package ai.swaadh.model;

import java.util.List;

import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A line in the cart that everyone at the table shares. */
@Entity
public class CartItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long sessionId;
    public long dishId;
    public long guestId;
    public int quantity;
    @Convert(converter = PreferenceList.class)
    public List<Preference> preferences;
    public String note;
}
