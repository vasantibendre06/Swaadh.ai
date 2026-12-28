package ai.swaadh.model;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findBySessionIdOrderById(long sessionId);
}
