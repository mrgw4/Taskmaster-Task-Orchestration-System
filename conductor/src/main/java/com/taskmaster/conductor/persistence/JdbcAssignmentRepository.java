package com.taskmaster.conductor.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * PostgreSQL JDBC implementation of {@link AssignmentRepository}.
 *
 * <p>Assignment creation is transactional. The Request counter update and
 * Assignment insert occur in the same transaction, so failed insertion rolls
 * back the sequence increment.</p>
 */
@Repository
public class JdbcAssignmentRepository implements AssignmentRepository {
    private static final String ALLOCATE_NUMBER = """
        UPDATE requests
        SET next_assignment_number = next_assignment_number + 1
        WHERE request_id = ?
        RETURNING next_assignment_number - 1
        """;

    private static final String INSERT = """
        INSERT INTO assignments (
            request_id,
            assignment_id,
            assignment_number,
            worker_id,
            status,
            assigned_at,
            finished_at,
            result_payload,
            failure_information
        )
        VALUES (?, ?, ?, ?, 'RUNNING', ?, NULL, ?::jsonb, ?::jsonb)
        """;

    private static final String FIND_BY_ID = """
        SELECT
            request_id,
            assignment_id,
            worker_id,
            status,
            assigned_at,
            finished_at,
            result_payload,
            failure_information
        FROM assignments
        WHERE assignment_id = ?
        """;

    private static final String FIND_BY_REQUEST = """
        SELECT
            request_id,
            assignment_id,
            worker_id,
            status,
            assigned_at,
            finished_at,
            result_payload,
            failure_information
        FROM assignments
        WHERE request_id = ?
        ORDER BY assignment_number
        """;

    private static final String FIND_BY_WORKER = """
        SELECT
            request_id,
            assignment_id,
            worker_id,
            status,
            assigned_at,
            finished_at,
            result_payload,
            failure_information
        FROM assignments
        WHERE worker_id = ?
        ORDER BY assigned_at, assignment_id
        """;

    private static final String RECORD_SUCCESS = """
        UPDATE assignments
        SET status = 'SUCCEEDED',
            finished_at = ?,
            result_payload = ?::jsonb,
            failure_information = NULL
        WHERE assignment_id = ?
          AND status = 'RUNNING'
        """;

    private static final String RECORD_FAILURE = """
        UPDATE assignments
        SET status = 'FAILED',
            finished_at = ?,
            result_payload = NULL,
            failure_information = ?::jsonb
        WHERE assignment_id = ?
          AND status = 'RUNNING'
        """;

    private static final String CANCEL = """
        UPDATE assignments
        SET status = 'CANCELED',
            finished_at = ?,
            result_payload = NULL,
            failure_information = NULL
        WHERE assignment_id = ?
          AND status = 'RUNNING'
        """;

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private static final RowMapper<Assignment> ASSIGNMENT_ROW_MAPPER =
        (resultSet, rowNumber) -> new Assignment(
            resultSet.getString("request_id"),
            resultSet.getString("assignment_id"),
            resultSet.getString("worker_id"),
            resultSet.getString("status"),
            resultSet.getTimestamp("assigned_at").toInstant(),
            toInstant(resultSet.getTimestamp("finished_at")),
            toJsonNode(resultSet.getString("result_payload")),
            toJsonNode(resultSet.getString("failure_information"))
        );

    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates a repository using the supplied Spring JDBC template.
     *
     * @param jdbcTemplate (JdbcTemplate) configured PostgreSQL JDBC template
     */
    public JdbcAssignmentRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public Assignment create(String requestId, String workerId, Instant assignedAt) {
        long assignmentNumber = jdbcTemplate.queryForObject(
            ALLOCATE_NUMBER,
            Long.class,
            requestId
        );
        String assignmentId = requestId + "_" + assignmentNumber;

        jdbcTemplate.update(
            INSERT,
            requestId,
            assignmentId,
            assignmentNumber,
            workerId,
            Timestamp.from(assignedAt),
            null,
            null
        );

        return new Assignment(
            requestId,
            assignmentId,
            workerId,
            "RUNNING",
            assignedAt,
            null,
            null,
            null
        );
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Assignment> findById(String assignmentId) {
        List<Assignment> assignments = jdbcTemplate.query(
            FIND_BY_ID,
            ASSIGNMENT_ROW_MAPPER,
            assignmentId
        );

        return assignments.stream().findFirst();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Assignment> findAllByRequestId(String requestId) {
        return jdbcTemplate.query(
            FIND_BY_REQUEST,
            ASSIGNMENT_ROW_MAPPER,
            requestId
        );
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Assignment> findAllByWorkerId(String workerId) {
        return jdbcTemplate.query(
            FIND_BY_WORKER,
            ASSIGNMENT_ROW_MAPPER,
            workerId
        );
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean recordSuccess(
        String assignmentId,
        @Nullable JsonNode resultPayload,
        Instant finishedAt
    ) {
        int updated = jdbcTemplate.update(
            RECORD_SUCCESS,
            Timestamp.from(finishedAt),
            toJson(resultPayload),
            assignmentId
        );

        return updated == 1;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean recordFailure(
        String assignmentId,
        @Nullable JsonNode failureInformation,
        Instant finishedAt
    ) {
        int updated = jdbcTemplate.update(
            RECORD_FAILURE,
            Timestamp.from(finishedAt),
            toJson(failureInformation),
            assignmentId
        );

        return updated == 1;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean cancel(String assignmentId, Instant finishedAt) {
        int updated = jdbcTemplate.update(
            CANCEL,
            Timestamp.from(finishedAt),
            assignmentId
        );

        return updated == 1;
    }

    private static @Nullable String toJson(@Nullable JsonNode jsonNode) {
        return jsonNode == null ? null : JSON_MAPPER.writeValueAsString(jsonNode);
    }

    private static @Nullable JsonNode toJsonNode(@Nullable String json) {
        return json == null ? null : JSON_MAPPER.readTree(json);
    }

    private static @Nullable Instant toInstant(@Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
