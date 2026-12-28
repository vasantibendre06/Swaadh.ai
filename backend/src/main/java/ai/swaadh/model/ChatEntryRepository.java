package ai.swaadh.model;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatEntryRepository extends JpaRepository<ChatEntry, Long> {
    List<ChatEntry> findTop40ByGuestIdOrderByIdDesc(long guestId);

    int countByGuestIdAndRoleAndCreatedAtAfter(long guestId, ChatEntry.Role role, Instant since);
}
