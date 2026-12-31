package com.taskmaster.conductor.persistence;

/**
 * Persistent requirement metadata associated with a Job.
 *
 * @param jobName (String) name of the owning Job
 * @param requirementName (String) requirement name within that Job
 * @param requirementType (String) declared requirement type
 * @param mandatory (boolean) whether the requirement is mandatory
 */
public record JobRequirement(
    String jobName,
    String requirementName,
    String requirementType,
    boolean mandatory
) {
}
