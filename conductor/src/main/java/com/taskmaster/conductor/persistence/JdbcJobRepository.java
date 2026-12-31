package com.taskmaster.conductor.persistence;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcJobRepository implements JobRepository {
    private static final String INSERT =
        "INSERT INTO jobs (job_name, description) VALUES (?, ?)";

    private static final String FIND_BY_NAME =
        "SELECT job_name, description FROM jobs WHERE job_name = ?";

    private static final String FIND_ALL =
        "SELECT job_name, description FROM jobs ORDER BY job_name";

    private static final RowMapper<Job> JOB_ROW_MAPPER =
        (resultSet, rowNumber) -> new Job(
            resultSet.getString("job_name"),
            resultSet.getString("description")
        );

    private final JdbcTemplate jdbcTemplate;

    public JdbcJobRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void create(Job job) {
        jdbcTemplate.update(
            INSERT,
            job.jobName(),
            job.description()
        );
    }

    @Override
    public Optional<Job> findByName(String jobName) {
        List<Job> jobs = jdbcTemplate.query(
            FIND_BY_NAME,
            JOB_ROW_MAPPER,
            jobName
        );

        return jobs.stream().findFirst();
    }

    @Override
    public List<Job> findAll() {
        return jdbcTemplate.query(FIND_ALL, JOB_ROW_MAPPER);
    }
}
