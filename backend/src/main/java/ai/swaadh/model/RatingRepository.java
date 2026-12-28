package ai.swaadh.model;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RatingRepository extends JpaRepository<Rating, Long> {
    Optional<Rating> findByGuestId(long guestId);
}
