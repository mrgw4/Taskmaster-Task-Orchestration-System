package com.taskmaster.conductor.persistence;

import java.sql.ResultSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcJobRequirementRepositoryTest {
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final JdbcJobRequirementRepository repository = new JdbcJobRequirementRepository(jdbcTemplate);

    @Test
    void addForwardsMandatoryFalse() {
        repository.add(new JobRequirement("resize_image", "record_count", "integer", false));

        verify(jdbcTemplate).update(
            anyString(),
            eq("resize_image"),
            eq("record_count"),
            eq("integer"),
            eq(false)
        );
    }

    @Test
    void findAllByJobNameReturnsJdbcTemplateResults() {
        List<JobRequirement> expected = List.of(
            new JobRequirement("resize_image", "height", "integer", true),
            new JobRequirement("resize_image", "width", "integer", false)
        );

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<JobRequirement>>any(),
                eq("resize_image")
            )
        )
            .thenReturn(expected);

        List<JobRequirement> result = repository.findAllByJobName("resize_image");

        assertEquals(expected, result);
    }

    @Test
    void findAllByJobNameInvokesRowMapperAndMapsBothMandatoryValues() throws Exception {
        ResultSet mandatoryResultSet = mock(ResultSet.class);
        when(mandatoryResultSet.getString("job_name")).thenReturn("resize_image");
        when(mandatoryResultSet.getString("requirement_name")).thenReturn("height");
        when(mandatoryResultSet.getString("requirement_type")).thenReturn("integer");
        when(mandatoryResultSet.getBoolean("mandatory")).thenReturn(true);

        ResultSet optionalResultSet = mock(ResultSet.class);
        when(optionalResultSet.getString("job_name")).thenReturn("resize_image");
        when(optionalResultSet.getString("requirement_name")).thenReturn("width");
        when(optionalResultSet.getString("requirement_type")).thenReturn("integer");
        when(optionalResultSet.getBoolean("mandatory")).thenReturn(false);

        when(
            jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<JobRequirement>>any(),
                eq("resize_image")
            )
        ).thenAnswer(invocation -> {
            RowMapper<JobRequirement> rowMapper = invocation.getArgument(1);
            return List.of(
                rowMapper.mapRow(mandatoryResultSet, 0),
                rowMapper.mapRow(optionalResultSet, 1)
            );
        });

        List<JobRequirement> mapped =
            repository.findAllByJobName("resize_image");

        assertEquals(
            List.of(
                new JobRequirement("resize_image", "height", "integer", true),
                new JobRequirement("resize_image", "width", "integer", false)
            ),
            mapped
        );
    }
}
