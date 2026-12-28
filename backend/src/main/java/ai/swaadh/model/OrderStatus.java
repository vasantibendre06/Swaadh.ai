package ai.swaadh.model;

public enum OrderStatus {
    NEW, COOKING, READY, SERVED,
    /** Every dish in the order was cancelled. */
    CANCELLED
}
