package ai.swaadh.model;

import java.util.List;

import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A dish in an order, with the name, price and tax it was ordered at. */
@Entity
public class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long orderId;
    public long dishId;
    public String dishName;
    public long unitPricePaise;
    public int taxBasisPoints;
    public boolean alcohol;
    public int quantity;
    @Convert(converter = PreferenceList.class)
    public List<Preference> preferences;
    public String note;
    @Enumerated(EnumType.STRING)
    public OrderItemStatus status;
}
