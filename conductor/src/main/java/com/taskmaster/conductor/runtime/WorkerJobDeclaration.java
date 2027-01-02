package com.taskmaster.conductor.runtime;

import java.util.Objects;

import tools.jackson.databind.JsonNode;

/**
 * One original Worker capability declaration for a Job type.
 *
 * <p>
 * Requirements are copied defensively and must be a JSON object. Exact
 * duplicate declarations are deduplicated by {@link WorkerRuntime}.
 * </p>
 *
 * @param jobName      (String) Job type identifier
 * @param requirements (JsonNode) complete acceptance criteria object
 */
public record WorkerJobDeclaration(
    String jobName,
    JsonNode requirements) {
    public WorkerJobDeclaration {
        Objects.requireNonNull(jobName, "jobName");
        Objects.requireNonNull(requirements, "requirements");
        if (jobName.isBlank()) {
            throw new IllegalArgumentException("jobName must not be blank");
        }
        if (!requirements.isObject()) {
            throw new IllegalArgumentException(
                "requirements must be a JSON object"
            );
        }
        requirements = requirements.deepCopy();
    }

    /**
     * Returns a defensive copy of the requirements object.
     *
     * @return (JsonNode) copied requirements object
     */
    @Override
    public JsonNode requirements() {
        return requirements.deepCopy();
    }
}
