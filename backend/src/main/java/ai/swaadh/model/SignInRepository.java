package ai.swaadh.model;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SignInRepository extends JpaRepository<SignIn, Long> {
    Optional<SignIn> findByTokenHashAndExpiresAtAfter(String tokenHash, Instant now);

    void deleteByTokenHash(String tokenHash);

    void deleteByExpiresAtBefore(Instant now);

    void deleteByRestaurantIdAndRole(long restaurantId, Role role);
}
