package com.taskmaster.conductor.persistence;

import java.time.Instant;
import java.util.Optional;

/**
 * Spring JDBC access to persistent Worker identity and active-key state.
 *
 * <p>The repository accepts already-hashed key bytes. Key generation and
 * hashing belong outside this persistence contract.</p>
 */
public interface WorkerRepository {
    /**
     * Inserts a Worker identity.
     *
     * @throws org.springframework.dao.DuplicateKeyException if the Worker ID or active key hash already exists
     * @throws org.springframework.dao.DataIntegrityViolationException if database constraints reject the Worker
     * @param worker (Worker) schema-valid Worker to insert
     */
    void create(Worker worker);

    /**
     * Finds a Worker by persistent identity.
     *
     * @param workerId (String) Worker identity
     * @return (Optional&lt;Worker&gt;) Worker including removed Workers; empty when absent
     */
    Optional<Worker> findById(String workerId);

    /**
     * Updates last-seen time for an active Worker.
     *
     * @param workerId (String) Worker identity
     * @param receiptTime (Instant) Conductor receipt timestamp for a valid heartbeat
     * @return (boolean) true when one active Worker row was updated; false when missing or removed
     */
    boolean updateLastSeenAt(String workerId, Instant receiptTime);

    /**
     * Replaces the active key hash and expiry together for an active Worker.
     *
     * @throws org.springframework.dao.DuplicateKeyException if the replacement hash is already active for another Worker
     * @throws org.springframework.dao.DataIntegrityViolationException if hash length or key/expiry constraints reject the update
     * @param workerId (String) Worker identity
     * @param activeKeyHash (byte[]) already-hashed replacement key bytes
     * @param activeKeyExpiry (Instant) expiry of the replacement key
     * @return (boolean) true when one active Worker row was updated; false when missing or removed
     */
    boolean replaceActiveKey(String workerId, byte[] activeKeyHash, Instant activeKeyExpiry);

    /**
     * Removes an active Worker identity without deleting its historical row.
     *
     * @param workerId (String) Worker identity
     * @param removedAt (Instant) manual-removal timestamp
     * @return (boolean) true when one active Worker row was removed; false when missing or already removed
     */
    boolean remove(String workerId, Instant removedAt);
}
