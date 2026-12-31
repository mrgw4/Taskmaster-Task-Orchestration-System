package com.taskmaster.conductor.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * Spring JDBC access to persistent Request lifecycle and recovery state.
 *
 * <p>Request repository operations do not allocate Assignment numbers.
 * Assignment creation owns that counter through the Requests row.</p>
 */
public interface RequestRepository {
    /**
     * Inserts a Request.
     *
     * @throws org.springframework.dao.DuplicateKeyException if the Request ID already exists
     * @throws org.springframework.dao.DataIntegrityViolationException if the Job or constraints reject the Request
     * @param request (Request) Request to insert
     */
    void create(Request request);

    /**
     * Finds a Request by identifier.
     *
     * @param requestId (String) unique Request identifier
     * @return (Optional&lt;Request&gt;) Request when present; empty otherwise
     */
    Optional<Request> findById(String requestId);

    /**
     * Retrieves QUEUED Requests in creation order.
     *
     * @return (List&lt;Request&gt;) QUEUED Requests ordered by created_at and request_id; empty when none exist
     */
    List<Request> findQueuedInCreationOrder();

    /**
     * Retrieves QUEUED and RUNNING Requests in creation order.
     *
     * @return (List&lt;Request&gt;) active Requests ordered by created_at and request_id; empty when none exist
     */
    List<Request> findActiveInCreationOrder();

    /**
     * Retrieves RUNNING Requests that have an associated RUNNING Assignment.
     *
     * @return (List&lt;Request&gt;) outstanding RUNNING Requests ordered by created_at and request_id; empty when none exist
     */
    List<Request> findRunningWithOutstandingAssignmentInCreationOrder();

    /**
     * Replaces all supplied lifecycle fields for a Request.
     *
     * @param requestId (String) Request identifier
     * @param status (String) replacement lifecycle status
     * @param failureReason (String) replacement failure reason; may be null
     * @param startedAt (Instant) replacement start timestamp; may be null
     * @param finishedAt (Instant) replacement finish timestamp; may be null
     * @return (boolean) true when one Request row was updated; false when the Request is missing
     */
    boolean updateLifecycle(
        String requestId,
        String status,
        @Nullable String failureReason,
        @Nullable Instant startedAt,
        @Nullable Instant finishedAt
    );

    /**
     * Replaces the authoritative Assignment reference for a Request.
     *
     * @throws org.springframework.dao.DataIntegrityViolationException if the Assignment is missing or belongs to another Request
     * @param requestId (String) Request identifier
     * @param authoritativeAssignmentId (String) Assignment identifier; may be null to clear
     * @return (boolean) true when one Request row was updated; false when the Request is missing
     */
    boolean updateAuthoritativeAssignment(
        String requestId,
        @Nullable String authoritativeAssignmentId
    );
}
