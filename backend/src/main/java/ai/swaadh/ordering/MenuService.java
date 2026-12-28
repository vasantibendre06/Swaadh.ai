package ai.swaadh.ordering;

import ai.swaadh.common.Tenant;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ai.swaadh.common.LiveUpdates;
import ai.swaadh.common.Problem;
import ai.swaadh.model.CategoryRepository;
import ai.swaadh.model.Dish;
import ai.swaadh.model.DishRepository;
import ai.swaadh.model.Preference;

@Service
public class MenuService {
    public record DishView(long id, String name, String description, String taste, long pricePaise, boolean vegetarian,
            int spiceLevel, List<String> ingredients, List<String> allergens, List<Preference> preferences,
            int prepMinutes, boolean alcohol, boolean available, Long imageVersion, String imageCredit) {}
    public record CategoryView(long id, String name, List<DishView> dishes) {}

    private final CategoryRepository categories;
    private final DishRepository dishes;
    private final LiveUpdates live;

    MenuService(CategoryRepository categories, DishRepository dishes, LiveUpdates live) {
        this.categories = categories;
        this.dishes = dishes;
        this.live = live;
    }

    public List<CategoryView> menu() {
        List<Dish> all = dishes.findByRestaurantIdOrderBySortOrder(Tenant.id());
        return categories.findByRestaurantIdOrderBySortOrder(Tenant.id()).stream()
                .map(category -> new CategoryView(category.id, category.name,
                        all.stream().filter(dish -> dish.categoryId == category.id).map(MenuService::view).toList()))
                .toList();
    }

    @Transactional
    public void setAvailable(long dishId, boolean available) {
        dishes.findById(dishId).filter(d -> d.restaurantId == Tenant.id()).orElseThrow(() -> Problem.notFound("That dish isn't on the menu.")).available = available;
        live.changed(LiveUpdates.MENU, LiveUpdates.KITCHEN, LiveUpdates.STAFF);
    }

    private static DishView view(Dish d) {
        return new DishView(d.id, d.name, d.description, d.taste, d.pricePaise, d.vegetarian, d.spiceLevel,
                d.ingredients, d.allergens, d.preferences, d.prepMinutes, d.alcohol, d.available, d.imageVersion, d.imageCredit);
    }
}
