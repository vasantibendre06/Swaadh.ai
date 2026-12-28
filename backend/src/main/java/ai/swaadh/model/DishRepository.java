package ai.swaadh.model;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DishRepository extends JpaRepository<Dish, Long> {
    List<Dish> findByRestaurantIdOrderBySortOrder(long restaurantId);

    List<Dish> findByRestaurantId(long restaurantId);

    boolean existsByRestaurantIdAndNameIgnoreCase(long restaurantId, String name);

    boolean existsByRestaurantIdAndNameIgnoreCaseAndIdNot(long restaurantId, String name, long id);

    int countByCategoryId(long categoryId);
}
