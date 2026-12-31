package com.taskmaster.conductor.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

public interface RequestRepository {
    void create(Request request);

    Optional<Request> findById(String requestId);

    List<Request> findQueuedInCreationOrder();

    List<Request> findActiveInCreationOrder();

    List<Request> findRunningWithOutstandingAssignmentInCreationOrder();

    boolean updateLifecycle(
        String requestId,
        String status,
        @Nullable String failureReason,
        @Nullable Instant startedAt,
        @Nullable Instant finishedAt
    );

    boolean updateAuthoritativeAssignment(
        String requestId,
        @Nullable String authoritativeAssignmentId
    );
}
