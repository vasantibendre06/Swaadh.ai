package ai.swaadh.model;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

public interface TableSessionRepository extends JpaRepository<TableSession, Long> {
    Optional<TableSession> findByOpenTableId(long tableId);

    /** Only the id, so that locking the visit afterwards still reads its latest state. */
    @Query("select s.id from TableSession s where s.openTableId = :tableId")
    Optional<Long> findOpenId(long tableId);

    List<TableSession> findByOpenTableIdNotNull();

    /** Makes other changes to the same visit wait. Call it first in a transaction, before reading anything else. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from TableSession s where s.id = :id")
    Optional<TableSession> lock(long id);
}
