package com.taskmaster.conductor.persistence;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * PostgreSQL JDBC implementation of {@link JobRequirementRepository}.
 */
@Repository
public class JdbcJobRequirementRepository implements JobRequirementRepository {
    private static final String INSERT =
        """
        INSERT INTO job_requirements (
            job_name,
            requirement_name,
            requirement_type,
            mandatory
        )
        VALUES (?, ?, ?, ?)
        """;

    private static final String FIND_BY_JOB =
        """
        SELECT
            job_name,
            requirement_name,
            requirement_type,
            mandatory
        FROM job_requirements
        WHERE job_name = ?
        ORDER BY requirement_name
        """;

    private static final RowMapper<JobRequirement> JOB_REQUIREMENT_ROW_MAPPER =
        (resultSet, rowNumber) -> new JobRequirement(
            resultSet.getString("job_name"),
            resultSet.getString("requirement_name"),
            resultSet.getString("requirement_type"),
            resultSet.getBoolean("mandatory")
        );

    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates a repository using the supplied Spring JDBC template.
     *
     * @param jdbcTemplate (JdbcTemplate) configured PostgreSQL JDBC template
     */
    public JdbcJobRequirementRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void add(JobRequirement requirement) {
        jdbcTemplate.update(
            INSERT,
            requirement.jobName(),
            requirement.requirementName(),
            requirement.requirementType(),
            requirement.mandatory()
        );
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<JobRequirement> findAllByJobName(String jobName) {
        return jdbcTemplate.query(
            FIND_BY_JOB,
            JOB_REQUIREMENT_ROW_MAPPER,
            jobName
        );
    }
}
