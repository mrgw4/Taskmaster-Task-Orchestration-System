package com.taskmaster.conductor.persistence;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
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

class JdbcAssignmentRepositoryTest {
    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final JdbcAssignmentRepository repository = new JdbcAssignmentRepository(jdbcTemplate);

    @Test
    void createAllocatesNumberAndReturnsRunningAssignment() {
        when(
            jdbcTemplate.queryForObject(
                anyString(),
                eq(Long.class),
                eq("request-a")
            )
        ).thenReturn(1L);

        Assignment created = repository.create(
            "request-a",
            "worker-a",
            NOW
        );

        assertEquals("request-a", created.requestId());
        assertEquals("request-a_1", created.assignmentId());
        assertEquals("worker-a", created.workerId());
        assertEquals("RUNNING", created.status());
        assertEquals(NOW, created.assignedAt());
        assertNull(created.finishedAt());
        assertNull(created.resultPayload());
        assertNull(created.failureInformation());

        verify(jdbcTemplate).update(
            anyString(),
            eq("request-a"),
            eq("request-a_1"),
            eq(1L),
            eq("worker-a"),
            eq(Timestamp.from(NOW)),
            isNull(),
            isNull()
        );
    }

    @Test
    void createPropagatesMissingRequestException() {
        when(
            jdbcTemplate.queryForObject(
                anyString(),
                eq(Long.class),
                eq("missing-request")
            )
        ).thenThrow(new EmptyResultDataAccessException(1));

        assertThrows(
            EmptyResultDataAccessException.class,
            () -> repository.create("missing-request", "worker-a", NOW)
        );
    }

    @Test
    void createPropagatesFailedInsertException() {
        when(
            jdbcTemplate.queryForObject(
                anyString(),
                eq(Long.class),
                eq("request-a")
            )
        ).thenReturn(1L);
        when(
            jdbcTemplate.update(
                anyString(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any()
            )
        ).thenThrow(new DataIntegrityViolationException("insert failed"));

        assertThrows(
            DataIntegrityViolationException.class,
            () -> repository.create("request-a", "worker-a", NOW)
        );
    }

    @Test
    void findByIdReturnsEmptyWhenNoRowExists() {
        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Assignment>>any(),
                eq("missing-assignment")
            )
        ).thenReturn(List.of());

        Optional<Assignment> result = repository.findById("missing-assignment");

        assertTrue(result.isEmpty());
    }

    @Test
    void findByIdInvokesRowMapperAndMapsJsonAndTimestamps() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        JsonNode resultPayload = JSON_MAPPER.readTree("{\"value\":1}");
        JsonNode failureInformation = JSON_MAPPER.readTree("{\"reason\":\"failed\"}");

        when(resultSet.getString("request_id")).thenReturn("request-a");
        when(resultSet.getString("assignment_id")).thenReturn("request-a_1");
        when(resultSet.getString("worker_id")).thenReturn("worker-a");
        when(resultSet.getString("status")).thenReturn("FAILED");
        when(resultSet.getTimestamp("assigned_at"))
            .thenReturn(Timestamp.from(NOW));
        when(resultSet.getTimestamp("finished_at"))
            .thenReturn(Timestamp.from(NOW.plusSeconds(10)));
        when(resultSet.getString("result_payload"))
            .thenReturn(resultPayload.toString());
        when(resultSet.getString("failure_information"))
            .thenReturn(failureInformation.toString());

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Assignment>>any(),
                eq("request-a_1")
            )
        ).thenAnswer(invocation -> {
            RowMapper<Assignment> rowMapper = invocation.getArgument(1);
            return List.of(rowMapper.mapRow(resultSet, 0));
        });

        Assignment mapped = repository.findById("request-a_1").orElseThrow();

        assertEquals("request-a", mapped.requestId());
        assertEquals("request-a_1", mapped.assignmentId());
        assertEquals("worker-a", mapped.workerId());
        assertEquals("FAILED", mapped.status());
        assertEquals(NOW, mapped.assignedAt());
        assertEquals(NOW.plusSeconds(10), mapped.finishedAt());
        assertEquals(resultPayload, mapped.resultPayload());
        assertEquals(failureInformation, mapped.failureInformation());
    }

    @Test
    void rowMapperMapsNullableJsonPayloads() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);

        when(resultSet.getString("request_id")).thenReturn("request-a");
        when(resultSet.getString("assignment_id")).thenReturn("request-a_1");
        when(resultSet.getString("worker_id")).thenReturn("worker-a");
        when(resultSet.getString("status")).thenReturn("RUNNING");
        when(resultSet.getTimestamp("assigned_at"))
            .thenReturn(Timestamp.from(NOW));
        when(resultSet.getTimestamp("finished_at"))
            .thenReturn(Timestamp.from(NOW.plusSeconds(10)));
        when(resultSet.getString("result_payload")).thenReturn(null);
        when(resultSet.getString("failure_information")).thenReturn(null);

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Assignment>>any(),
                eq("request-a_1")
            )
        ).thenAnswer(invocation -> {
            RowMapper<Assignment> rowMapper = invocation.getArgument(1);
            return List.of(rowMapper.mapRow(resultSet, 0));
        });

        Assignment mapped = repository.findById("request-a_1").orElseThrow();

        assertNull(mapped.resultPayload());
        assertNull(mapped.failureInformation());
    }

    @Test
    void rowMapperMapsNullFinishedTimestamp() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        JsonNode resultPayload = JSON_MAPPER.readTree("{\"value\":1}");
        JsonNode failureInformation = JSON_MAPPER.readTree("{\"reason\":\"failed\"}");

        when(resultSet.getString("request_id")).thenReturn("request-a");
        when(resultSet.getString("assignment_id")).thenReturn("request-a_1");
        when(resultSet.getString("worker_id")).thenReturn("worker-a");
        when(resultSet.getString("status")).thenReturn("RUNNING");
        when(resultSet.getTimestamp("assigned_at"))
            .thenReturn(Timestamp.from(NOW));
        when(resultSet.getTimestamp("finished_at")).thenReturn(null);
        when(resultSet.getString("result_payload"))
            .thenReturn(resultPayload.toString());
        when(resultSet.getString("failure_information"))
            .thenReturn(failureInformation.toString());

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Assignment>>any(),
                eq("request-a_1")
            )
        ).thenAnswer(invocation -> {
            RowMapper<Assignment> rowMapper = invocation.getArgument(1);
            return List.of(rowMapper.mapRow(resultSet, 0));
        });

        Assignment mapped = repository.findById("request-a_1").orElseThrow();

        assertNull(mapped.finishedAt());
        assertEquals(resultPayload, mapped.resultPayload());
        assertEquals(failureInformation, mapped.failureInformation());
    }

    @Test
    void findAllByRequestIdReturnsJdbcTemplateResults() {
        List<Assignment> expected = List.of(
            new Assignment(
                "request-a",
                "request-a_1",
                "worker-a",
                "RUNNING",
                NOW,
                null,
                null,
                null
            )
        );

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Assignment>>any(),
                eq("request-a")
            )
        ).thenReturn(expected);

        assertEquals(
            expected,
            repository.findAllByRequestId("request-a")
        );
    }

    @Test
    void findAllByWorkerIdReturnsJdbcTemplateResults() {
        List<Assignment> expected = List.of(
            new Assignment(
                "request-a",
                "request-a_1",
                "worker-a",
                "RUNNING",
                NOW,
                null,
                null,
                null
            )
        );

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Assignment>>any(),
                eq("worker-a")
            )
        ).thenReturn(expected);

        assertEquals(
            expected,
            repository.findAllByWorkerId("worker-a")
        );
    }

    @Test
    void recordSuccessForwardsJsonAndReturnsUpdateCount() {
        JsonNode payload = JSON_MAPPER.readTree("{\"value\":1}");
        when(
            jdbcTemplate.update(
                anyString(),
                eq(Timestamp.from(NOW)),
                eq(payload.toString()),
                eq("request-a_1")
            )
        ).thenReturn(1);

        assertTrue(
            repository.recordSuccess(
                "request-a_1",
                payload,
                NOW
            )
        );
    }

    @Test
    void recordFailureForwardsJsonAndReturnsUpdateCount() {
        JsonNode failure = JSON_MAPPER.readTree("{\"reason\":\"failed\"}");
        when(
            jdbcTemplate.update(
                anyString(),
                eq(Timestamp.from(NOW)),
                eq(failure.toString()),
                eq("request-a_1")
            )
        ).thenReturn(1);

        assertTrue(
            repository.recordFailure(
                "request-a_1",
                failure,
                NOW
            )
        );
    }

    @Test
    void recordFailureReturnsFalseForZeroUpdatedRows() {
        JsonNode failure = JSON_MAPPER.readTree("{\"reason\":\"failed\"}");
        when(
            jdbcTemplate.update(
                anyString(),
                eq(Timestamp.from(NOW)),
                eq(failure.toString()),
                eq("request-a_1")
            )
        ).thenReturn(0);

        assertFalse(
            repository.recordFailure(
                "request-a_1",
                failure,
                NOW
            )
        );
    }

    @Test
    void recordSuccessReturnsFalseForZeroUpdatedRows() {
        when(
            jdbcTemplate.update(
                anyString(),
                eq(Timestamp.from(NOW)),
                isNull(),
                eq("request-a_1")
            )
        ).thenReturn(0);

        assertFalse(
            repository.recordSuccess(
                "request-a_1",
                null,
                NOW
            )
        );
    }

    @Test
    void cancelForwardsTimestampAndReturnsUpdateCount() {
        when(
            jdbcTemplate.update(
                anyString(),
                eq(Timestamp.from(NOW)),
                eq("request-a_1")
            )
        ).thenReturn(1);

        assertTrue(repository.cancel("request-a_1", NOW));
    }

    @Test
    void cancelReturnsFalseForZeroUpdatedRows() {
        when(
            jdbcTemplate.update(
                anyString(),
                eq(Timestamp.from(NOW)),
                eq("request-a_1")
            )
        ).thenReturn(0);

        assertFalse(repository.cancel("request-a_1", NOW));
    }
}
