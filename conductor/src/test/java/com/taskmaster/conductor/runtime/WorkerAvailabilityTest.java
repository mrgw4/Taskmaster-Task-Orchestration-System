package com.taskmaster.conductor.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class WorkerAvailabilityTest {
    @Test
    void definesExactAvailabilityStates() {
        assertArrayEquals(
            new WorkerAvailability[] {
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT,
                WorkerAvailability.RECONCILING,
                WorkerAvailability.AVAILABLE
            },
            WorkerAvailability.values()
        );
    }
}
