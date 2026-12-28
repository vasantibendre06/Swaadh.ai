package ai.swaadh.ordering;

/** A guest whose cookie has been checked against the table in the address. Every guest action needs one. */
public record Visit(long tableId, long sessionId, long guestId) {}
