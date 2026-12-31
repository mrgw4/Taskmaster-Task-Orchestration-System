package com.taskmaster.conductor.runtime;

/**
 * Current state of one Worker execution slot reported by heartbeat.
 */
public enum WorkerSlotStatus {
    /**
     * The slot is available and waiting for an Assignment.
     */
    WAITING,

    /**
     * The slot has an Assignment and is preparing to execute it or actively
     * executing it.
     */
    WORKING,

    /**
     * The slot received cancellation and is stopping its Assignment.
     */
    CANCELLING
}
