package com.taskmaster.conductor.persistence;

import java.util.List;
import java.util.Optional;

/**
 * Spring JDBC access to persistent Job definitions.
 */
public interface JobRepository {
    /**
     * Inserts a Job.
     *
     * @throws org.springframework.dao.DuplicateKeyException if the Job name already exists
     * @throws org.springframework.dao.DataIntegrityViolationException if database constraints reject the Job
     * @param job (Job) Job to insert
     */
    void create(Job job);

    /**
     * Finds a Job by operation name.
     *
     * @param jobName (String) unique operation name
     * @return (Optional&lt;Job&gt;) Job when present; otherwise an empty Optional
     */
    Optional<Job> findByName(String jobName);

    /**
     * Retrieves all Jobs ordered by operation name.
     *
     * @return (List&lt;Job&gt;) Jobs in ascending job_name order; empty when none exist
     */
    List<Job> findAll();
}
