package ai.swaadh.model;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    List<Category> findByRestaurantIdOrderBySortOrder(long restaurantId);
    java.util.Optional<Category> findByRestaurantIdAndNameIgnoreCase(long restaurantId, String name);
}
