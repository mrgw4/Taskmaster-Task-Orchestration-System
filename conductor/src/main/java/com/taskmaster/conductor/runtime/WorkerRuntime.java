package com.taskmaster.conductor.runtime;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Runtime representation of one connected Worker.
 *
 * <p>
 * This model holds runtime-only declarations, registered capacity,
 * conductor-approved slot state, heartbeat time, connection generation and
 * availability. Persistent authentication fields and WebSocket sessions are
 * intentionally excluded.
 * </p>
 *
 * <p>
 * AWAITING_INITIAL_HEARTBEAT has no heartbeat timestamp and no approved slots.
 * RECONCILING has a heartbeat timestamp and may retain no approved slots or a
 * complete approved slot collection. AVAILABLE has a heartbeat timestamp and a
 * complete slot collection matching registered capacity.
 * </p>
 *
 * @param workerId             (String) persistent Worker identity
 * @param declarations         (List&lt;WorkerJobDeclaration&gt;) original
 *                             deduplicated capability declarations
 * @param capacity             (int) registered positive execution capacity
 * @param slots                (List&lt;WorkerSlot&gt;) conductor-approved
 *                             reconciled slots
 * @param lastHeartbeatAt      (Instant) optional most recent valid heartbeat
 *                             timestamp; may be null only while awaiting
 *                             initial heartbeat
 * @param connectionGeneration (long) positive current-connection generation
 * @param availability         (WorkerAvailability) current
 *                             availability/reconciliation state
 */
public record WorkerRuntime(
    String workerId,
    List<WorkerJobDeclaration> declarations,
    int capacity,
    List<WorkerSlot> slots,
    @Nullable Instant lastHeartbeatAt,
    long connectionGeneration,
    WorkerAvailability availability) {
    public WorkerRuntime {
        Objects.requireNonNull(workerId, "workerId");
        Objects.requireNonNull(declarations, "declarations");
        Objects.requireNonNull(slots, "slots");
        Objects.requireNonNull(availability, "availability");

        if (workerId.isBlank()) {
            throw new IllegalArgumentException("workerId must not be blank");
        }
        if (declarations.isEmpty()) {
            throw new IllegalArgumentException(
                "declarations must not be empty"
            );
        }
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        if (connectionGeneration <= 0) {
            throw new IllegalArgumentException(
                "connectionGeneration must be positive"
            );
        }

        declarations = List.copyOf(
            new LinkedHashSet<>(declarations)
        );
        slots = List.copyOf(slots);
        validateAvailability(
            availability,
            lastHeartbeatAt,
            slots,
            capacity
        );
    }

    private static void validateAvailability(
        WorkerAvailability availability,
        @Nullable Instant lastHeartbeatAt,
        List<WorkerSlot> slots,
        int capacity) {
        if (availability == WorkerAvailability.AWAITING_INITIAL_HEARTBEAT) {
            if (lastHeartbeatAt != null || !slots.isEmpty()) {
                throw new IllegalArgumentException(
                    "AWAITING_INITIAL_HEARTBEAT requires no heartbeat and no approved slots"
                );
            }
            return;
        }

        if (lastHeartbeatAt == null) {
            throw new IllegalArgumentException(
                "RECONCILING and AVAILABLE require a heartbeat timestamp"
            );
        }

        if (availability == WorkerAvailability.RECONCILING) {
            if (!slots.isEmpty() && slots.size() != capacity) {
                throw new IllegalArgumentException(
                    "RECONCILING slots must be empty or match capacity"
                );
            }
            return;
        }

        if (slots.size() != capacity) {
            throw new IllegalArgumentException(
                "AVAILABLE slots must match capacity"
            );
        }
    }
}
