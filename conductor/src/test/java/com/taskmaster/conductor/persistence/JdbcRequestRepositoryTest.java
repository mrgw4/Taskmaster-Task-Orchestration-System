package com.taskmaster.conductor.persistence;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcRequestRepositoryTest {
    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final JdbcRequestRepository repository =
        new JdbcRequestRepository(jdbcTemplate);

    @Test
    void createForwardsAllFieldsAndNullableLifecycleValues() {
        JsonNode requirements = JSON_MAPPER.readTree("{\"record_count\":10}");
        JsonNode originalRequest =
            JSON_MAPPER.readTree("{\"jobName\":\"process_csv\"}");
        Request request = new Request(
            "request-a",
            "process_csv",
            requirements,
            originalRequest,
            "QUEUED",
            null,
            NOW,
            null,
            null,
            null,
            1
        );

        repository.create(request);

        verify(jdbcTemplate).update(
            anyString(),
            eq("request-a"),
            eq("process_csv"),
            eq(requirements.toString()),
            eq(originalRequest.toString()),
            eq("QUEUED"),
            isNull(),
            eq(Timestamp.from(NOW)),
            isNull(),
            isNull(),
            isNull(),
            eq(1L)
        );
    }

    @Test
    void createPropagatesDuplicateKeyException() {
        Request request = request("request-a", "QUEUED");
        when(jdbcTemplate.update(
            anyString(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any()
        )).thenThrow(new DuplicateKeyException("duplicate"));

        assertThrows(
            DuplicateKeyException.class,
            () -> repository.create(request)
        );
    }

    @Test
    void findByIdReturnsEmptyWhenNoRowExists() {
        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<Request>>any(),
            eq("missing-request")
        )).thenReturn(List.of());

        Optional<Request> result = repository.findById("missing-request");

        assertTrue(result.isEmpty());
    }

    @Test
    void findByIdInvokesRowMapperAndMapsJsonAndTimestamps() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        JsonNode requirements = JSON_MAPPER.readTree("{\"record_count\":10}");
        JsonNode originalRequest =
            JSON_MAPPER.readTree("{\"jobName\":\"process_csv\"}");

        when(resultSet.getString("request_id")).thenReturn("request-a");
        when(resultSet.getString("job_name")).thenReturn("process_csv");
        when(resultSet.getString("requirements"))
            .thenReturn(requirements.toString());
        when(resultSet.getString("original_request"))
            .thenReturn(originalRequest.toString());
        when(resultSet.getString("status")).thenReturn("RUNNING");
        when(resultSet.getString("failure_reason")).thenReturn(null);
        when(resultSet.getTimestamp("created_at"))
            .thenReturn(Timestamp.from(NOW));
        when(resultSet.getTimestamp("started_at"))
            .thenReturn(Timestamp.from(NOW.plusSeconds(10)));
        when(resultSet.getTimestamp("finished_at")).thenReturn(null);
        when(resultSet.getString("authoritative_assignment_id"))
            .thenReturn("request-a_1");
        when(resultSet.getLong("next_assignment_number")).thenReturn(2L);

        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<Request>>any(),
            eq("request-a")
        )).thenAnswer(invocation -> {
            RowMapper<Request> rowMapper = invocation.getArgument(1);
            return List.of(rowMapper.mapRow(resultSet, 0));
        });

        Request mapped = repository.findById("request-a").orElseThrow();

        assertEquals("request-a", mapped.requestId());
        assertEquals("process_csv", mapped.jobName());
        assertEquals(requirements, mapped.requirements());
        assertEquals(originalRequest, mapped.originalRequest());
        assertEquals("RUNNING", mapped.status());
        assertNull(mapped.failureReason());
        assertEquals(NOW, mapped.createdAt());
        assertEquals(NOW.plusSeconds(10), mapped.startedAt());
        assertNull(mapped.finishedAt());
        assertEquals("request-a_1", mapped.authoritativeAssignmentId());
        assertEquals(2L, mapped.nextAssignmentNumber());
    }

    @Test
    void findQueuedInCreationOrderReturnsJdbcTemplateResults() {
        List<Request> expected = List.of(request("request-a", "QUEUED"));
        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<Request>>any()
        )).thenReturn(expected);

        assertEquals(
            expected,
            repository.findQueuedInCreationOrder()
        );
    }

    @Test
    void findActiveInCreationOrderReturnsJdbcTemplateResults() {
        List<Request> expected = List.of(
            request("request-a", "QUEUED"),
            request("request-b", "RUNNING")
        );
        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<Request>>any()
        )).thenReturn(expected);

        assertEquals(
            expected,
            repository.findActiveInCreationOrder()
        );
    }

    @Test
    void findRunningWithOutstandingAssignmentReturnsJdbcTemplateResults() {
        List<Request> expected = List.of(request("request-a", "RUNNING"));
        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<Request>>any()
        )).thenReturn(expected);

        assertEquals(
            expected,
            repository.findRunningWithOutstandingAssignmentInCreationOrder()
        );
    }

    @Test
    void updateLifecycleForwardsNullsAndReturnsUpdateCount() {
        when(jdbcTemplate.update(
            anyString(),
            eq("FAILED"),
            isNull(),
            isNull(),
            eq(Timestamp.from(NOW.plusSeconds(20))),
            eq("request-a")
        )).thenReturn(1);

        assertTrue(repository.updateLifecycle(
            "request-a",
            "FAILED",
            null,
            null,
            NOW.plusSeconds(20)
        ));
    }

    @Test
    void updateLifecycleReturnsFalseForZeroUpdatedRows() {
        when(jdbcTemplate.update(
            anyString(),
            eq("RUNNING"),
            isNull(),
            eq(Timestamp.from(NOW)),
            isNull(),
            eq("missing-request")
        )).thenReturn(0);

        assertFalse(repository.updateLifecycle(
            "missing-request",
            "RUNNING",
            null,
            NOW,
            null
        ));
    }

    @Test
    void updateAuthoritativeAssignmentForwardsNullAndReturnsUpdateCount() {
        when(jdbcTemplate.update(
            anyString(),
            isNull(),
            eq("request-a")
        )).thenReturn(1);

        assertTrue(repository.updateAuthoritativeAssignment(
            "request-a",
            null
        ));
    }

    @Test
    void updateAuthoritativeAssignmentReturnsFalseForMissingRequest() {
        when(jdbcTemplate.update(
            anyString(),
            eq("request-a_1"),
            eq("missing-request")
        )).thenReturn(0);

        assertFalse(repository.updateAuthoritativeAssignment(
            "missing-request",
            "request-a_1"
        ));
    }

    private Request request(String requestId, String status) {
        return new Request(
            requestId,
            "process_csv",
            JSON_MAPPER.readTree("{\"record_count\":10}"),
            JSON_MAPPER.readTree("{\"jobName\":\"process_csv\"}"),
            status,
            null,
            NOW,
            null,
            null,
            null,
            1
        );
    }
}
