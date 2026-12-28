package ai.swaadh.model;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReturnRequestRepository extends JpaRepository<ReturnRequest, Long> {
    boolean existsByOpenItemId(long itemId);

    boolean existsBySessionIdAndStatus(long sessionId, ReturnRequest.Status status);

    List<ReturnRequest> findBySessionIdOrderById(long sessionId);

    List<ReturnRequest> findByStatusOrderByCreatedAt(ReturnRequest.Status status);

    List<ReturnRequest> findByOrderItemIdInOrderById(Collection<Long> itemIds);

    @Query("select r.sessionId from ReturnRequest r where r.id = :id")
    Optional<Long> findSessionId(long id);
}
