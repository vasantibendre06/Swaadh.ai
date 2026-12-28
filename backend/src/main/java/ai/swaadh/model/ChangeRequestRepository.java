package ai.swaadh.model;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeRequestRepository extends JpaRepository<ChangeRequest, Long> {
    boolean existsByOpenItemId(long itemId);

    List<ChangeRequest> findByOpenItemIdIn(Collection<Long> itemIds);

    List<ChangeRequest> findByOrderItemIdInOrderById(Collection<Long> itemIds);
}
