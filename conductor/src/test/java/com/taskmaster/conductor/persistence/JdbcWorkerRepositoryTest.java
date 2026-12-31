package com.taskmaster.conductor.persistence;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcWorkerRepositoryTest {
    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");
    private static final Instant EXPIRY = NOW.plusSeconds(3600);

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final JdbcWorkerRepository repository = new JdbcWorkerRepository(jdbcTemplate);

    @Test
    void createForwardsAllFieldsAndNullableName() {
        byte[] hash = new byte[32];
        hash[0] = 7;

        repository.create(new Worker("worker-a", hash, EXPIRY, null, NOW, NOW, null));

        verify(jdbcTemplate).update(
            anyString(),
            eq("worker-a"),
            aryEq(hash),
            eq(Timestamp.from(EXPIRY)),
            isNull(),
            eq(Timestamp.from(NOW)),
            eq(Timestamp.from(NOW)),
            isNull()
        );
    }

    @Test
    void createForwardsRemovedWorkerNullKeyFields() {
        repository.create(new Worker("removed-worker", null, null, "Removed", NOW, NOW, NOW));

        verify(jdbcTemplate).update(
            anyString(),
            eq("removed-worker"),
            isNull(),
            isNull(),
            eq("Removed"),
            eq(Timestamp.from(NOW)),
            eq(Timestamp.from(NOW)),
            eq(Timestamp.from(NOW))
        );
    }

    @Test
    void createPropagatesDuplicateKeyException() {
        byte[] hash = new byte[32];

        org.mockito.Mockito.doThrow(new DuplicateKeyException("duplicate")).when(jdbcTemplate).update(
            anyString(),
            eq("worker-a"),
            aryEq(hash),
            eq(Timestamp.from(EXPIRY)),
            isNull(),
            eq(Timestamp.from(NOW)),
            eq(Timestamp.from(NOW)),
            isNull()
        );

        assertThrows(
            DuplicateKeyException.class,
            () -> repository.create(new Worker("worker-a", hash, EXPIRY, null, NOW, NOW, null))
        );
    }

    @Test
    void findByIdReturnsEmptyWhenNoRowExists() {
        when(
            jdbcTemplate.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Worker>>any(), eq("missing-worker"))
        ).thenReturn(List.of());

        Optional<Worker> result = repository.findById("missing-worker");

        assertTrue(result.isEmpty());
    }

    @Test
    void findByIdInvokesRowMapperAndMapsTimestampFields() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        byte[] hash = new byte[32];
        hash[1] = 5;

        when(resultSet.getString("worker_id")).thenReturn("worker-a");
        when(resultSet.getBytes("active_key_hash")).thenReturn(hash);
        when(resultSet.getTimestamp("active_key_expiry")).thenReturn(Timestamp.from(EXPIRY));
        when(resultSet.getString("name")).thenReturn("Worker A");
        when(resultSet.getTimestamp("created_at")).thenReturn(Timestamp.from(NOW));
        when(resultSet.getTimestamp("last_seen_at")).thenReturn(Timestamp.from(NOW.plusSeconds(10)));
        when(resultSet.getTimestamp("removed_at")).thenReturn(null);

        when(jdbcTemplate.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Worker>>any(), eq("worker-a")))
            .thenAnswer(invocation -> {
                RowMapper<Worker> rowMapper = invocation.getArgument(1);
                return List.of(rowMapper.mapRow(resultSet, 0));
            });

        Worker mapped = repository.findById("worker-a").orElseThrow();

        assertEquals("worker-a", mapped.workerId());
        assertArrayEquals(hash, mapped.activeKeyHash());
        assertEquals(EXPIRY, mapped.activeKeyExpiry());
        assertEquals("Worker A", mapped.name());
        assertEquals(NOW, mapped.createdAt());
        assertEquals(NOW.plusSeconds(10), mapped.lastSeenAt());
        assertNull(mapped.removedAt());
    }

    @Test
    void rowMapperMapsNullableKeyAndRemovedFields() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);

        when(resultSet.getString("worker_id")).thenReturn("removed-worker");
        when(resultSet.getBytes("active_key_hash")).thenReturn(null);
        when(resultSet.getTimestamp("active_key_expiry")).thenReturn(null);
        when(resultSet.getString("name")).thenReturn(null);
        when(resultSet.getTimestamp("created_at")).thenReturn(Timestamp.from(NOW));
        when(resultSet.getTimestamp("last_seen_at")).thenReturn(Timestamp.from(NOW));
        when(resultSet.getTimestamp("removed_at")).thenReturn(Timestamp.from(NOW.plusSeconds(20)));

        when(
            jdbcTemplate.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Worker>>any(), eq("removed-worker"))
        ).thenAnswer(invocation -> {
            RowMapper<Worker> rowMapper = invocation.getArgument(1);
            return List.of(rowMapper.mapRow(resultSet, 0));
        });

        Worker mapped = repository.findById("removed-worker").orElseThrow();

        assertNull(mapped.activeKeyHash());
        assertNull(mapped.activeKeyExpiry());
        assertNull(mapped.name());
        assertEquals(NOW.plusSeconds(20), mapped.removedAt());
    }

    @Test
    void workerDefensiveCopiesAndContentEquality() {
        byte[] original = new byte[32];
        original[0] = 9;
        Worker worker = new Worker("worker-a", original, EXPIRY, null, NOW, NOW, null);

        original[0] = 4;
        assertEquals(9, worker.activeKeyHash()[0]);

        byte[] returned = worker.activeKeyHash();
        returned[0] = 3;
        assertEquals(9, worker.activeKeyHash()[0]);

        byte[] expectedHash = new byte[32];
        expectedHash[0] = 9;

        Worker equal = new Worker("worker-a", expectedHash, EXPIRY, null, NOW, NOW, null);

        assertEquals(worker, equal);
        assertEquals(worker.hashCode(), equal.hashCode());
    }

    @Test
    void updateLastSeenReturnsTrueForOneUpdatedRow() {
        when(jdbcTemplate.update(anyString(), eq(Timestamp.from(NOW)), eq("worker-a"))).thenReturn(1);

        assertTrue(repository.updateLastSeenAt("worker-a", NOW));
    }

    @Test
    void updateLastSeenReturnsFalseForZeroUpdatedRows() {
        when(jdbcTemplate.update(anyString(), eq(Timestamp.from(NOW)), eq("worker-a"))).thenReturn(0);

        assertFalse(repository.updateLastSeenAt("worker-a", NOW));
    }

    @Test
    void replaceActiveKeyForwardsHashAndExpiry() {
        byte[] hash = new byte[32];
        hash[2] = 8;

        when(jdbcTemplate.update(anyString(), aryEq(hash), eq(Timestamp.from(EXPIRY)), eq("worker-a"))).thenReturn(1);

        assertTrue(repository.replaceActiveKey("worker-a", hash, EXPIRY));
    }

    @Test
    void replaceActiveKeyReturnsFalseForZeroUpdatedRows() {
        when(jdbcTemplate.update(anyString(), aryEq(new byte[32]), eq(Timestamp.from(EXPIRY)), eq("worker-a")))
            .thenReturn(0);

        assertFalse(repository.replaceActiveKey("worker-a", new byte[32], EXPIRY));
    }

    @Test
    void replaceActiveKeyPropagatesDuplicateKeyException() {
        when(jdbcTemplate.update(anyString(), any(byte[].class), eq(Timestamp.from(EXPIRY)), eq("worker-a")))
            .thenThrow(new DuplicateKeyException("duplicate"));

        assertThrows(DuplicateKeyException.class, () -> repository.replaceActiveKey("worker-a", new byte[32], EXPIRY));
    }

    @Test
    void removeForwardsTimestampAndReturnsUpdateCount() {
        when(jdbcTemplate.update(anyString(), eq(Timestamp.from(NOW)), eq("worker-a"))).thenReturn(1);

        assertTrue(repository.remove("worker-a", NOW));
    }

    @Test
    void removeReturnsFalseForZeroUpdatedRows() {
        when(jdbcTemplate.update(anyString(), eq(Timestamp.from(NOW)), eq("worker-a"))).thenReturn(0);

        assertFalse(repository.remove("worker-a", NOW));
    }
}
