package com.taskmaster.conductor.persistence;

import java.util.List;
import java.util.Optional;

public interface JobRepository {
    void create(Job job);

    Optional<Job> findByName(String jobName);

    List<Job> findAll();
}
