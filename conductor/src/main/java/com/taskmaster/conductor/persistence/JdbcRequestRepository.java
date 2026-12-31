package com.taskmaster.conductor.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * PostgreSQL JDBC implementation of {@link RequestRepository}.
 *
 * <p>JSONB payloads are converted to and from Jackson JsonNode. Lifecycle
 * updates replace the supplied fields explicitly, including null values.</p>
 */
@Repository
public class JdbcRequestRepository implements RequestRepository {
    private static final String INSERT = """
        INSERT INTO requests (
            request_id,
            job_name,
            requirements,
            original_request,
            status,
            failure_reason,
            created_at,
            started_at,
            finished_at,
            authoritative_assignment_id,
            next_assignment_number
        )
        VALUES (?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?, ?, ?, ?)
        """;

    private static final String FIND_BY_ID = """
        SELECT
            request_id,
            job_name,
            requirements,
            original_request,
            status,
            failure_reason,
            created_at,
            started_at,
            finished_at,
            authoritative_assignment_id,
            next_assignment_number
        FROM requests
        WHERE request_id = ?
        """;

    private static final String FIND_QUEUED = """
        SELECT
            request_id,
            job_name,
            requirements,
            original_request,
            status,
            failure_reason,
            created_at,
            started_at,
            finished_at,
            authoritative_assignment_id,
            next_assignment_number
        FROM requests
        WHERE status = 'QUEUED'
        ORDER BY created_at, request_id
        """;

    private static final String FIND_ACTIVE = """
        SELECT
            request_id,
            job_name,
            requirements,
            original_request,
            status,
            failure_reason,
            created_at,
            started_at,
            finished_at,
            authoritative_assignment_id,
            next_assignment_number
        FROM requests
        WHERE status IN ('QUEUED', 'RUNNING')
        ORDER BY created_at, request_id
        """;

    private static final String FIND_RUNNING_WITH_OUTSTANDING_ASSIGNMENT = """
        SELECT
            r.request_id,
            r.job_name,
            r.requirements,
            r.original_request,
            r.status,
            r.failure_reason,
            r.created_at,
            r.started_at,
            r.finished_at,
            r.authoritative_assignment_id,
            r.next_assignment_number
        FROM requests r
        WHERE r.status = 'RUNNING'
          AND EXISTS (
              SELECT 1
              FROM assignments a
              WHERE a.request_id = r.request_id
                AND a.status = 'RUNNING'
          )
        ORDER BY r.created_at, r.request_id
        """;

    private static final String UPDATE_LIFECYCLE = """
        UPDATE requests
        SET status = ?,
            failure_reason = ?,
            started_at = ?,
            finished_at = ?
        WHERE request_id = ?
        """;

    private static final String UPDATE_AUTHORITATIVE_ASSIGNMENT = """
        UPDATE requests
        SET authoritative_assignment_id = ?
        WHERE request_id = ?
        """;

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private static final RowMapper<Request> REQUEST_ROW_MAPPER =
        (resultSet, rowNumber) -> new Request(
            resultSet.getString("request_id"),
            resultSet.getString("job_name"),
            toJsonNode(resultSet.getString("requirements")),
            toJsonNode(resultSet.getString("original_request")),
            resultSet.getString("status"),
            resultSet.getString("failure_reason"),
            resultSet.getTimestamp("created_at").toInstant(),
            toInstant(resultSet.getTimestamp("started_at")),
            toInstant(resultSet.getTimestamp("finished_at")),
            resultSet.getString("authoritative_assignment_id"),
            resultSet.getLong("next_assignment_number")
        );

    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates a repository using the supplied Spring JDBC template.
     *
     * @param jdbcTemplate (JdbcTemplate) configured PostgreSQL JDBC template
     */
    public JdbcRequestRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void create(Request request) {
        jdbcTemplate.update(
            INSERT,
            request.requestId(),
            request.jobName(),
            toJson(request.requirements()),
            toJson(request.originalRequest()),
            request.status(),
            request.failureReason(),
            Timestamp.from(request.createdAt()),
            toTimestamp(request.startedAt()),
            toTimestamp(request.finishedAt()),
            request.authoritativeAssignmentId(),
            request.nextAssignmentNumber()
        );
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Request> findById(String requestId) {
        List<Request> requests = jdbcTemplate.query(
            FIND_BY_ID,
            REQUEST_ROW_MAPPER,
            requestId
        );

        return requests.stream().findFirst();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Request> findQueuedInCreationOrder() {
        return jdbcTemplate.query(FIND_QUEUED, REQUEST_ROW_MAPPER);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Request> findActiveInCreationOrder() {
        return jdbcTemplate.query(FIND_ACTIVE, REQUEST_ROW_MAPPER);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Request> findRunningWithOutstandingAssignmentInCreationOrder() {
        return jdbcTemplate.query(
            FIND_RUNNING_WITH_OUTSTANDING_ASSIGNMENT,
            REQUEST_ROW_MAPPER
        );
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean updateLifecycle(
        String requestId,
        String status,
        @Nullable String failureReason,
        @Nullable Instant startedAt,
        @Nullable Instant finishedAt
    ) {
        int updated = jdbcTemplate.update(
            UPDATE_LIFECYCLE,
            status,
            failureReason,
            toTimestamp(startedAt),
            toTimestamp(finishedAt),
            requestId
        );

        return updated == 1;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean updateAuthoritativeAssignment(
        String requestId,
        @Nullable String authoritativeAssignmentId
    ) {
        int updated = jdbcTemplate.update(
            UPDATE_AUTHORITATIVE_ASSIGNMENT,
            authoritativeAssignmentId,
            requestId
        );

        return updated == 1;
    }

    private static String toJson(JsonNode jsonNode) {
        return JSON_MAPPER.writeValueAsString(jsonNode);
    }

    private static JsonNode toJsonNode(String json) {
        return JSON_MAPPER.readTree(json);
    }

    private static @Nullable Timestamp toTimestamp(@Nullable Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static @Nullable Instant toInstant(@Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
