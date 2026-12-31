package com.taskmaster.conductor.runtime;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * One execution slot reported by a Worker heartbeat and accepted into conductor
 * runtime state.
 *
 * <p>
 * A WAITING slot has neither Request ID nor Assignment ID. WORKING and
 * CANCELLING slots have both IDs. Present IDs must be non-null and not blank.
 * Metrics are copied on construction and on access so callers cannot mutate the
 * slot's state through either the original map or an accessor.
 * </p>
 *
 * @param status       (WorkerSlotStatus) current slot status
 * @param metrics      (Map&lt;String, String&gt;) required metrics collection;
 *                     may be empty
 * @param requestId    (String) optional Request identifier; null only when no
 *                     Assignment is occupied
 * @param assignmentId (String) optional Assignment identifier; null only when
 *                     no Assignment is occupied
 */
public record WorkerSlot(
    WorkerSlotStatus status,
    Map<String, String> metrics,
    @Nullable String requestId,
    @Nullable String assignmentId) {
    public WorkerSlot {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(metrics, "metrics");
        metrics = Map.copyOf(metrics);
        validateIds(status, requestId, assignmentId);
    }

    /**
     * Returns a mutable defensive copy of the metrics map.
     *
     * @return (Map&lt;String, String&gt;) copy of the metrics; empty when no
     *         metrics were reported
     */
    @Override
    public Map<String, String> metrics() {
        return new HashMap<>(metrics);
    }

    private static void validateIds(
        WorkerSlotStatus status,
        @Nullable String requestId,
        @Nullable String assignmentId) {
        if (status == WorkerSlotStatus.WAITING) {
            if (requestId != null || assignmentId != null) {
                throw new IllegalArgumentException(
                    "WAITING slots must not have requestId or assignmentId"
                );
            }
            return;
        }

        if (requestId == null || assignmentId == null) {
            throw new IllegalArgumentException(
                "WORKING and CANCELLING slots require requestId and assignmentId"
            );
        }
        if (requestId.isBlank() || assignmentId.isBlank()) {
            throw new IllegalArgumentException(
                "requestId and assignmentId must not be blank"
            );
        }
    }
}
