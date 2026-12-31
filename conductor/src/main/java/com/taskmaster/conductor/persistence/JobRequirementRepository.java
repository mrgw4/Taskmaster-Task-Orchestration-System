package com.taskmaster.conductor.persistence;

import java.util.List;

public interface JobRequirementRepository {
    void add(JobRequirement requirement);

    List<JobRequirement> findAllByJobName(String jobName);
}
