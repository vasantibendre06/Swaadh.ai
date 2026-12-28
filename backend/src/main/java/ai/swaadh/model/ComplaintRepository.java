package ai.swaadh.model;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ComplaintRepository extends JpaRepository<Complaint, Long> {
    List<Complaint> findBySessionIdOrderById(long sessionId);

    List<Complaint> findByStatusOrderByCreatedAt(Complaint.Status status);

    int countBySessionIdAndStatus(long sessionId, Complaint.Status status);

    @Query("select c.sessionId from Complaint c where c.id = :id")
    Optional<Long> findSessionId(long id);
}
