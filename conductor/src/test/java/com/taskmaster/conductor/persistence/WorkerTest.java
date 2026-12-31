package com.taskmaster.conductor.persistence;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkerTest {
    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");

    private Worker createWorker() {
        return new Worker(
            "worker-a",
            new byte[] { 1, 2, 3 },
            NOW.plusSeconds(3600),
            "Worker A",
            NOW,
            NOW.plusSeconds(60),
            null
        );
    }

    @Test
    void equalsReturnsTrueForSameInstance() {
        Worker worker = createWorker();

        assertTrue(worker.equals(worker));
    }

    @Test
    void equalsReturnsTrueForEquivalentWorkers() {
        Worker worker = createWorker();
        Worker equivalent = createWorker();

        assertTrue(worker.equals(equivalent));
        assertTrue(equivalent.equals(worker));
        assertEquals(worker.hashCode(), equivalent.hashCode());
    }

    @Test
    void equalsReturnsFalseForDifferentWorkerId() {
        Worker worker = createWorker();
        Worker different = new Worker(
            "worker-b", worker.activeKeyHash(), worker.activeKeyExpiry(),
            worker.name(), worker.createdAt(), worker.lastSeenAt(), worker.removedAt()
        );

        assertFalse(worker.equals(different));
    }

    @Test
    void equalsReturnsFalseForDifferentActiveKeyHash() {
        Worker worker = createWorker();
        Worker different = new Worker(
            worker.workerId(), new byte[] { 1, 2, 4 }, worker.activeKeyExpiry(),
            worker.name(), worker.createdAt(), worker.lastSeenAt(), worker.removedAt()
        );

        assertFalse(worker.equals(different));
    }

    @Test
    void equalsReturnsFalseForDifferentActiveKeyExpiry() {
        Worker worker = createWorker();
        Worker different = new Worker(
            worker.workerId(), worker.activeKeyHash(), NOW.plusSeconds(7200),
            worker.name(), worker.createdAt(), worker.lastSeenAt(), worker.removedAt()
        );

        assertFalse(worker.equals(different));
    }

    @Test
    void equalsReturnsFalseForDifferentName() {
        Worker worker = createWorker();
        Worker different = new Worker(
            worker.workerId(), worker.activeKeyHash(), worker.activeKeyExpiry(),
            "Worker B", worker.createdAt(), worker.lastSeenAt(), worker.removedAt()
        );

        assertFalse(worker.equals(different));
    }

    @Test
    void equalsReturnsFalseForDifferentCreatedAt() {
        Worker worker = createWorker();
        Worker different = new Worker(
            worker.workerId(), worker.activeKeyHash(), worker.activeKeyExpiry(),
            worker.name(), NOW.minusSeconds(60), worker.lastSeenAt(), worker.removedAt()
        );

        assertFalse(worker.equals(different));
    }

    @Test
    void equalsReturnsFalseForDifferentLastSeenAt() {
        Worker worker = createWorker();
        Worker different = new Worker(
            worker.workerId(), worker.activeKeyHash(), worker.activeKeyExpiry(),
            worker.name(), worker.createdAt(), NOW.plusSeconds(120), worker.removedAt()
        );

        assertFalse(worker.equals(different));
    }

    @Test
    void equalsReturnsFalseForDifferentRemovedAt() {
        Worker worker = createWorker();
        Worker different = new Worker(
            worker.workerId(), worker.activeKeyHash(), worker.activeKeyExpiry(),
            worker.name(), worker.createdAt(), worker.lastSeenAt(), NOW.plusSeconds(180)
        );

        assertFalse(worker.equals(different));
    }

    @SuppressWarnings("unlikely-arg-type")
    @Test
    void equalsReturnsFalseForNullOrDifferentType() {
        Worker worker = createWorker();

        assertFalse(worker.equals(null));
        assertFalse(worker.equals("worker-a"));
    }

    @Test
    void constructorAndAccessorDefensivelyCopyActiveKeyHash() {
        byte[] original = { 1, 2, 3 };
        Worker worker = new Worker(
            "worker-a", original, NOW, "Worker A", NOW, NOW, null
        );

        original[0] = 9;
        assertArrayEquals(new byte[] { 1, 2, 3 }, worker.activeKeyHash());

        byte[] returned = worker.activeKeyHash();
        returned[0] = 9;
        assertArrayEquals(new byte[] { 1, 2, 3 }, worker.activeKeyHash());
    }

    @Test
    void activeKeyHashSupportsNull() {
        Worker worker = new Worker(
            "worker-a", null, NOW, "Worker A", NOW, NOW, null
        );

        assertSame(null, worker.activeKeyHash());
    }

    @Test
    void toStringRedactsActiveKeyHash() {
        Worker worker = createWorker();

        assertTrue(worker.toString().contains("activeKeyHash=[REDACTED]"));
        assertFalse(worker.toString().contains("[1, 2, 3]"));
    }
}