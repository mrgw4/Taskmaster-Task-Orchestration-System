package com.taskmaster.conductor.persistence;

import java.util.List;

/**
 * Spring JDBC access to persistent requirement metadata belonging to Jobs.
 */
public interface JobRequirementRepository {
    /**
     * Inserts one requirement for a Job.
     *
     * @throws org.springframework.dao.DuplicateKeyException if the Job/requirement-name pair already exists
     * @throws org.springframework.dao.DataIntegrityViolationException if the Job does not exist or constraints reject the requirement
     * @param requirement (JobRequirement) requirement to insert
     */
    void add(JobRequirement requirement);

    /**
     * Retrieves all requirements for a Job ordered by requirement name.
     *
     * @param jobName (String) owning Job operation name
     * @return (List&lt;JobRequirement&gt;) requirements in ascending requirement_name order; empty when none exist
     */
    List<JobRequirement> findAllByJobName(String jobName);
}
