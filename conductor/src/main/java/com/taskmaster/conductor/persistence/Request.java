package com.taskmaster.conductor.persistence;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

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
