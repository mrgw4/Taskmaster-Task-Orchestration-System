package com.taskmaster.conductor.persistence;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/**
 * Persistent Request invocation and lifecycle state.
 *
 * <p>A Request references a Job and retains normalized requirements plus the
 * original submitted payload. Lifecycle timestamps are nullable until their
 * corresponding state becomes available.</p>
 *
 * @param requestId (String) unique Request identifier
 * @param jobName (String) referenced Job operation name
 * @param requirements (JsonNode) normalized supplied requirements
 * @param originalRequest (JsonNode) original submitted Request information
 * @param status (String) QUEUED, RUNNING, SUCCEEDED or FAILED
 * @param failureReason (String) optional failure/cancellation reason; may be null
 * @param createdAt (Instant) Request creation timestamp
 * @param startedAt (Instant) optional execution-start timestamp; may be null
 * @param finishedAt (Instant) optional terminal timestamp; may be null
 * @param authoritativeAssignmentId (String) optional authoritative Assignment reference; may be null
 * @param nextAssignmentNumber (long) next per-Request Assignment sequence number
 */
public record Request(
    String requestId,
    String jobName,
    JsonNode requirements,
    JsonNode originalRequest,
    String status,
    @Nullable String failureReason,
    Instant createdAt,
    @Nullable Instant startedAt,
    @Nullable Instant finishedAt,
    @Nullable String authoritativeAssignmentId,
    long nextAssignmentNumber
) {
}
