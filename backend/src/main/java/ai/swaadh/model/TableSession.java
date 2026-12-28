package ai.swaadh.model;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** One visit to a table, from staff opening it to closing it. */
@Entity
public class TableSession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public long tableId;
    /** Same as tableId while open, empty once closed. The database allows each value once. */
    public Long openTableId;
    public Instant openedAt;
    public Instant closedAt;
    /** Goes up with every cart change, so one cart can be ordered only once. */
    public long cartVersion;
}
