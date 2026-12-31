package com.taskmaster.conductor.persistence;

import java.time.Instant;

import tools.jackson.databind.JsonNode;

public record Assignment(
    String requestId,
    String assignmentId,
    String workerId,
    String status,
    Instant assignedAt,
    Instant finishedAt,
    JsonNode resultPayload,
    JsonNode failureInformation
) {
}
