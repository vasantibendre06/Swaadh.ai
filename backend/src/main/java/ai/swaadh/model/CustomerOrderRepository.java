package ai.swaadh.model;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {
    List<CustomerOrder> findBySessionIdOrderById(long sessionId);

    Optional<CustomerOrder> findBySessionIdAndCartVersion(long sessionId, long cartVersion);

    /** Only the id, so that locking the visit afterwards still reads the order's latest state. */
    @Query("select o.sessionId from CustomerOrder o where o.id = :orderId")
    Optional<Long> findSessionId(long orderId);

    @Query("select o.sessionId from CustomerOrder o, OrderItem i, ChangeRequest r "
            + "where r.id = :requestId and i.id = r.orderItemId and o.id = i.orderId")
    Optional<Long> findSessionIdOfRequest(long requestId);

    List<CustomerOrder> findByStatusInOrderByPlacedAt(Collection<OrderStatus> statuses);
}
