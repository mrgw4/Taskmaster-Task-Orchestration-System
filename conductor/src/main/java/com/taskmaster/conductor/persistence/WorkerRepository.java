package com.taskmaster.conductor.persistence;

import java.time.Instant;
import java.util.Optional;

public interface WorkerRepository {
    void create(Worker worker);

    Optional<Worker> findById(String workerId);

    boolean updateLastSeenAt(String workerId, Instant receiptTime);

    boolean replaceActiveKey(String workerId, byte[] activeKeyHash, Instant activeKeyExpiry);

    boolean remove(String workerId, Instant removedAt);
}
