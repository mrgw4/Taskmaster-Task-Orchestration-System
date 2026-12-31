package com.taskmaster.conductor.persistence;

import org.jspecify.annotations.Nullable;

/**
 * Persistent definition of a Taskmaster operation type.
 *
 * @param jobName (String) unique operation name used as the database key
 * @param description (String) optional manually supplied description; may be null
 */
public record Job(
    String jobName,
    @Nullable String description
) {
}
