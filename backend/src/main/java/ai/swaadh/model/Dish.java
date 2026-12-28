package ai.swaadh.model;

import java.util.List;

import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A dish or drink on the menu. Only the restaurant sets these facts. */
@Entity
public class Dish {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long restaurantId;
    public long categoryId;
    public String name;
    public String description;
    public String taste;
    public long pricePaise;
    public boolean vegetarian;
    public int spiceLevel;
    @Convert(converter = TextList.class)
    public List<String> ingredients;
    @Convert(converter = TextList.class)
    public List<String> allergens;
    /** The quick preferences a guest may pick for this dish. */
    @Convert(converter = PreferenceList.class)
    public List<Preference> preferences;
    public int prepMinutes;
    public boolean alcohol;
    public boolean available;
    public int sortOrder;
    /** Set while the dish has a photo; changes with each new photo. */
    public Long imageVersion;
    /** Who took the photo and its license, when it isn't the owner's own. */
    public String imageCredit;
}
