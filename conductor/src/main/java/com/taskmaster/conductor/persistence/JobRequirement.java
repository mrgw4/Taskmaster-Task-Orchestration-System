package com.taskmaster.conductor.persistence;

public record JobRequirement(
    String jobName,
    String requirementName,
    String requirementType,
    boolean mandatory
) {
}
