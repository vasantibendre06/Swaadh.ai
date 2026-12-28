package ai.swaadh.model;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DiningTableRepository extends JpaRepository<DiningTable, Long> {
    Optional<DiningTable> findByQrToken(String qrToken);

    List<DiningTable> findByRestaurantIdOrderByNumber(long restaurantId);
    List<DiningTable> findByRestaurantId(long restaurantId);
    int countByRestaurantId(long restaurantId);
}
