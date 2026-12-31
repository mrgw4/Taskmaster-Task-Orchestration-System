package com.taskmaster.conductor.persistence;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/**
 * One execution attempt for a Request.
 *
 * <p>Assignment records are persistent historical execution attempts. A
 * Request may have multiple Assignments, including retries and reassignment.</p>
 *
 * @param requestId (String) parent Request identifier
 * @param assignmentId (String) unique Assignment identifier
 * @param workerId (String) Worker associated with this attempt
 * @param status (String) RUNNING, SUCCEEDED, FAILED or CANCELED
 * @param assignedAt (Instant) timestamp when the Assignment was assigned
 * @param finishedAt (Instant) optional completion/cancellation timestamp; may be null
 * @param resultPayload (JsonNode) optional opaque successful result; may be null
 * @param failureInformation (JsonNode) optional opaque failure information; may be null
 */
public record Assignment(
    String requestId,
    String assignmentId,
    String workerId,
    String status,
    Instant assignedAt,
    @Nullable Instant finishedAt,
    @Nullable JsonNode resultPayload,
    @Nullable JsonNode failureInformation
) {
}
