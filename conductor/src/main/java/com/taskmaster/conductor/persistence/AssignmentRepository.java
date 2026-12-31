package com.taskmaster.conductor.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/**
 * Spring JDBC access to persistent Assignment execution history.
 *
 * <p>Assignment creation owns per-Request sequence allocation through the
 * Requests table. Outcome updates only affect a currently RUNNING Assignment.</p>
 */
public interface AssignmentRepository {
    /**
     * Creates a RUNNING Assignment with the next per-Request sequence number.
     *
     * @throws org.springframework.dao.EmptyResultDataAccessException if the Request does not exist
     * @throws org.springframework.dao.DataIntegrityViolationException if the Worker or database constraints reject the insert
     * @param requestId (String) parent Request identifier
     * @param workerId (String) associated Worker identifier
     * @param assignedAt (Instant) Assignment timestamp
     * @return (Assignment) newly created RUNNING Assignment
     */
    Assignment create(String requestId, String workerId, Instant assignedAt);

    /**
     * Finds an Assignment by unique Assignment identifier.
     *
     * @param assignmentId (String) unique Assignment identifier
     * @return (Optional&lt;Assignment&gt;) Assignment when present; empty otherwise
     */
    Optional<Assignment> findById(String assignmentId);

    /**
     * Retrieves a Request's Assignment history ordered by sequence number.
     *
     * @param requestId (String) parent Request identifier
     * @return (List&lt;Assignment&gt;) historical Assignments in sequence order; empty when none exist
     */
    List<Assignment> findAllByRequestId(String requestId);

    /**
     * Retrieves a Worker's Assignment history ordered by assignment time and identifier.
     *
     * @param workerId (String) Worker identifier
     * @return (List&lt;Assignment&gt;) historical Assignments; empty when none exist
     */
    List<Assignment> findAllByWorkerId(String workerId);

    /**
     * Records a successful outcome for a currently RUNNING Assignment.
     *
     * @param assignmentId (String) Assignment identifier
     * @param resultPayload (JsonNode) optional opaque result; may be null
     * @param finishedAt (Instant) completion timestamp
     * @return (boolean) true when one RUNNING Assignment was updated; false when missing or terminal
     */
    boolean recordSuccess(
        String assignmentId,
        @Nullable JsonNode resultPayload,
        Instant finishedAt
    );

    /**
     * Records a failed outcome for a currently RUNNING Assignment.
     *
     * @param assignmentId (String) Assignment identifier
     * @param failureInformation (JsonNode) optional opaque failure information; may be null
     * @param finishedAt (Instant) completion timestamp
     * @return (boolean) true when one RUNNING Assignment was updated; false when missing or terminal
     */
    boolean recordFailure(
        String assignmentId,
        @Nullable JsonNode failureInformation,
        Instant finishedAt
    );

    /**
     * Cancels a currently RUNNING Assignment.
     *
     * @param assignmentId (String) Assignment identifier
     * @param finishedAt (Instant) cancellation timestamp
     * @return (boolean) true when one RUNNING Assignment was canceled; false when missing or terminal
     */
    boolean cancel(String assignmentId, Instant finishedAt);
}
