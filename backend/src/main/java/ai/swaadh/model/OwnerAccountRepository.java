package ai.swaadh.model;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OwnerAccountRepository extends JpaRepository<OwnerAccount, Long> {
    Optional<OwnerAccount> findByEmail(String email);
    boolean existsByEmail(String email);
    Optional<OwnerAccount> findFirstByRestaurantId(long restaurantId);
}
