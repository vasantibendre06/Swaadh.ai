package ai.swaadh.model;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ServiceRequestRepository extends JpaRepository<ServiceRequest, Long> {
    List<ServiceRequest> findBySessionIdOrderById(long sessionId);

    List<ServiceRequest> findByStatusInOrderByCreatedAt(Collection<ServiceRequest.Status> statuses);

    @Query("select r.sessionId from ServiceRequest r where r.id = :id")
    Optional<Long> findSessionId(long id);
}
