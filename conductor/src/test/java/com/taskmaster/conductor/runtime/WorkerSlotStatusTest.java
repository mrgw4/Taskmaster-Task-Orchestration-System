package com.taskmaster.conductor.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class WorkerSlotStatusTest {
    @Test
    void definesExactSlotStatuses() {
        assertArrayEquals(
            new WorkerSlotStatus[] {
                WorkerSlotStatus.WAITING,
                WorkerSlotStatus.WORKING,
                WorkerSlotStatus.CANCELLING
            },
            WorkerSlotStatus.values()
        );
    }
}
