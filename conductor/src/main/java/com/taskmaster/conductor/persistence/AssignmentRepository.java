package com.taskmaster.conductor.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import tools.jackson.databind.JsonNode;

public interface AssignmentRepository {
    Assignment create(String requestId, String workerId, Instant assignedAt);

    Optional<Assignment> findById(String assignmentId);

    List<Assignment> findAllByRequestId(String requestId);

    List<Assignment> findAllByWorkerId(String workerId);

    boolean recordSuccess(
        String assignmentId,
        JsonNode resultPayload,
        Instant finishedAt
    );

    boolean recordFailure(
        String assignmentId,
        JsonNode failureInformation,
        Instant finishedAt
    );

    boolean cancel(String assignmentId, Instant finishedAt);
}
