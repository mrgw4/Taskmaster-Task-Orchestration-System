package com.taskmaster.conductor.runtime;

/**
 * Current availability and reconciliation state of a connected Worker.
 */
public enum WorkerAvailability {
    /**
     * The connection has registered but its initial heartbeat has not been
     * reconciled.
     */
    AWAITING_INITIAL_HEARTBEAT,

    /**
     * A heartbeat has been received and the conductor is reconciling its slots.
     */
    RECONCILING,

    /**
     * The Worker has completed initial reconciliation and may be considered
     * for Assignment eligibility subject to current capacity.
     */
    AVAILABLE
}
