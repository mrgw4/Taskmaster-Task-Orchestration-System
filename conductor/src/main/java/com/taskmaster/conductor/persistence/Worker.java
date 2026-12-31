package com.taskmaster.conductor.persistence;

import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Persistent identity and authentication-key state for a Worker.
 *
 * <p>The key hash is a SHA-256 hash supplied by authentication code. This
 * model never contains a plaintext Worker key.</p>
 *
 * @param workerId (String) persistent Worker identity
 * @param activeKeyHash (byte[]) optional 32-byte SHA-256 hash; may be null for a removed Worker
 * @param activeKeyExpiry (Instant) optional active-key expiry; may be null for a removed Worker
 * @param name (String) optional user-assigned name; may be null
 * @param createdAt (Instant) registration timestamp
 * @param lastSeenAt (Instant) timestamp of the most recent valid heartbeat
 * @param removedAt (Instant) optional manual-removal timestamp; may be null
 */
public record Worker(String workerId,
    @Nullable byte[] activeKeyHash,
    @Nullable Instant activeKeyExpiry,
    @Nullable String name,
    Instant createdAt,
    Instant lastSeenAt,
    @Nullable Instant removedAt) {
    public Worker {
        activeKeyHash = copy(activeKeyHash);
    }

    /**
     * Returns a defensive copy of the active key hash.
     *
     * @return (byte[]) copied hash bytes, or null when no active key exists
     */
    @Override
    public @Nullable byte[] activeKeyHash() {
        return copy(activeKeyHash);
    }

    /**
     * Compares all persisted Worker fields, using content equality for the key hash.
     *
     * @param other (Object) object to compare; may be null
     * @return (boolean) true when both objects represent the same Worker state
     */
    @Override
    public boolean equals(@Nullable Object other) {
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

    /**
     * Returns a hash based on all Worker fields and key-hash contents.
     *
     * @return (int) hash code
     */
    @Override
    public int hashCode() {
        int result = Objects.hash(workerId, activeKeyExpiry, name, createdAt, lastSeenAt, removedAt);
        return 31 * result + Arrays.hashCode(activeKeyHash);
    }

    /**
     * Returns a diagnostic representation with the key hash redacted.
     *
     * @return (String) safe Worker description
     */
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

    private static @Nullable byte[] copy(@Nullable byte[] value) {
        return value == null ? null : Arrays.copyOf(value, value.length);
    }
}
