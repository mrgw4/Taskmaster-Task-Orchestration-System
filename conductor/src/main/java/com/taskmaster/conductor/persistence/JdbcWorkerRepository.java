package com.taskmaster.conductor.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import org.jspecify.annotations.Nullable;

/**
 * PostgreSQL JDBC implementation of {@link WorkerRepository}.
 *
 * <p>Key hashes and expiry values are persisted exactly as supplied. This
 * repository never generates or hashes authentication keys.</p>
 */
@Repository
public class JdbcWorkerRepository implements WorkerRepository {
    private static final String INSERT = """
        INSERT INTO workers (
            worker_id,
            active_key_hash,
            active_key_expiry,
            name,
            created_at,
            last_seen_at,
            removed_at
        )
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """;

    private static final String FIND_BY_ID = """
        SELECT
            worker_id,
            active_key_hash,
            active_key_expiry,
            name,
            created_at,
            last_seen_at,
            removed_at
        FROM workers
        WHERE worker_id = ?
        """;

    private static final String UPDATE_LAST_SEEN = """
        UPDATE workers
        SET last_seen_at = ?
        WHERE worker_id = ?
          AND removed_at IS NULL
        """;

    private static final String REPLACE_ACTIVE_KEY = """
        UPDATE workers
        SET active_key_hash = ?,
            active_key_expiry = ?
        WHERE worker_id = ?
          AND removed_at IS NULL
        """;

    private static final String REMOVE = """
        UPDATE workers
        SET active_key_hash = NULL,
            active_key_expiry = NULL,
            removed_at = ?
        WHERE worker_id = ?
          AND removed_at IS NULL
        """;

    private static final RowMapper<Worker> WORKER_ROW_MAPPER = (resultSet, rowNumber) -> new Worker(
        resultSet.getString("worker_id"),
        resultSet.getBytes("active_key_hash"),
        toInstant(resultSet.getTimestamp("active_key_expiry")),
        resultSet.getString("name"),
        resultSet.getTimestamp("created_at").toInstant(),
        resultSet.getTimestamp("last_seen_at").toInstant(),
        toInstant(resultSet.getTimestamp("removed_at"))
    );

    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates a repository using the supplied Spring JDBC template.
     *
     * @param jdbcTemplate (JdbcTemplate) configured PostgreSQL JDBC template
     */
    public JdbcWorkerRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void create(Worker worker) {
        jdbcTemplate.update(
            INSERT,
            worker.workerId(),
            worker.activeKeyHash(),
            toTimestamp(worker.activeKeyExpiry()),
            worker.name(),
            toTimestamp(worker.createdAt()),
            toTimestamp(worker.lastSeenAt()),
            toTimestamp(worker.removedAt())
        );
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Worker> findById(String workerId) {
        List<Worker> workers = jdbcTemplate.query(FIND_BY_ID, WORKER_ROW_MAPPER, workerId);

        return workers.stream().findFirst();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean updateLastSeenAt(String workerId, Instant receiptTime) {
        int updated = jdbcTemplate.update(UPDATE_LAST_SEEN, Timestamp.from(receiptTime), workerId);

        return updated == 1;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean replaceActiveKey(String workerId, byte[] activeKeyHash, Instant activeKeyExpiry) {
        int updated = jdbcTemplate.update(REPLACE_ACTIVE_KEY, activeKeyHash, Timestamp.from(activeKeyExpiry), workerId);

        return updated == 1;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean remove(String workerId, Instant removedAt) {
        int updated = jdbcTemplate.update(REMOVE, Timestamp.from(removedAt), workerId);

        return updated == 1;
    }

    private static @Nullable Timestamp toTimestamp(@Nullable Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static @Nullable Instant toInstant(@Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
