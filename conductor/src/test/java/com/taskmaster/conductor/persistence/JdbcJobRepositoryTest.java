package com.taskmaster.conductor.persistence;

import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcJobRepositoryTest {
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final JdbcJobRepository repository = new JdbcJobRepository(jdbcTemplate);

    @Test
    void createForwardsNullableDescription() {
        repository.create(new Job("resize_image", null));

        verify(jdbcTemplate).update(
            anyString(),
            eq("resize_image"),
            isNull()
        );
    }

    @Test
    void findByNameReturnsEmptyWhenNoRowExists() {
        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Job>>any(),
                eq("missing_job")
            )
        ).thenReturn(List.of());

        Optional<Job> result = repository.findByName("missing_job");

        assertTrue(result.isEmpty());
    }

    @Test
    void findByNameInvokesRowMapperAndMapsNullableDescription() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getString("job_name")).thenReturn("resize_image");
        when(resultSet.getString("description")).thenReturn(null);

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Job>>any(),
                eq("resize_image")
            )
        ).thenAnswer(invocation -> {
            RowMapper<Job> rowMapper = invocation.getArgument(1);
            return List.of(rowMapper.mapRow(resultSet, 0));
        });

        Job mapped = repository.findByName("resize_image").orElseThrow();

        assertEquals("resize_image", mapped.jobName());
        assertNull(mapped.description());
    }

    @Test
    void findByNameInvokesRowMapperAndMapsNonNullDescription() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getString("job_name")).thenReturn("resize_image");
        when(resultSet.getString("description")).thenReturn("Resize images");

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Job>>any(),
                eq("resize_image")
            )
        ).thenAnswer(invocation -> {
            RowMapper<Job> rowMapper = invocation.getArgument(1);
            return List.of(rowMapper.mapRow(resultSet, 0));
        });

        Job mapped = repository.findByName("resize_image").orElseThrow();

        assertEquals("resize_image", mapped.jobName());
        assertEquals("Resize images", mapped.description());
    }

    @Test
    void findAllReturnsJdbcTemplateResults() {
        List<Job> expected = List.of(
            new Job("alpha", null),
            new Job("beta", "Beta")
        );

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Job>>any()
            )
        ).thenReturn(expected);

        List<Job> result = repository.findAll();

        assertEquals(expected, result);
    }
}
