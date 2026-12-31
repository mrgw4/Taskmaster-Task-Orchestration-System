package com.taskmaster.conductor.persistence;

import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;

public record Worker(String workerId,
    byte[] activeKeyHash,
    Instant activeKeyExpiry,
    String name,
    Instant createdAt,
    Instant lastSeenAt,
    Instant removedAt) {
    public Worker {
        activeKeyHash = copy(activeKeyHash);
    }

    @Override
    public byte[] activeKeyHash() {
        return copy(activeKeyHash);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Worker worker)) {
            return false;
        }

        return Objects.equals(workerId, worker.workerId) && Arrays.equals(activeKeyHash, worker.activeKeyHash)
            && Objects.equals(activeKeyExpiry, worker.activeKeyExpiry) && Objects.equals(name, worker.name)
            && Objects.equals(createdAt, worker.createdAt) && Objects.equals(lastSeenAt, worker.lastSeenAt)
            && Objects.equals(removedAt, worker.removedAt);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(workerId, activeKeyExpiry, name, createdAt, lastSeenAt, removedAt);
        return 31 * result + Arrays.hashCode(activeKeyHash);
    }

    @Override
    public String toString() {
        return "Worker[" +
            "workerId=" + workerId +
            ", activeKeyHash=[REDACTED]" +
            ", activeKeyExpiry=" + activeKeyExpiry +
            ", name=" + name +
            ", createdAt=" + createdAt +
            ", lastSeenAt=" + lastSeenAt +
            ", removedAt=" + removedAt +
            "]";
    }

    private static byte[] copy(byte[] value) {
        return value == null ? null : Arrays.copyOf(value, value.length);
    }
}
