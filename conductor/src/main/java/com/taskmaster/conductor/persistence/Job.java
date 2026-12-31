package com.taskmaster.conductor.persistence;

import org.jspecify.annotations.Nullable;

public record Job(
    String jobName,
    @Nullable String description
) {
}
