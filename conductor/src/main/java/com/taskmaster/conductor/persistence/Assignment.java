package com.taskmaster.conductor.persistence;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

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
