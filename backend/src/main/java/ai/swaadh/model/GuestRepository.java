package ai.swaadh.model;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface GuestRepository extends JpaRepository<Guest, Long> {
    Optional<Guest> findByTokenHash(String tokenHash);

    int countBySessionId(long sessionId);

    List<Guest> findBySessionId(long sessionId);
}
