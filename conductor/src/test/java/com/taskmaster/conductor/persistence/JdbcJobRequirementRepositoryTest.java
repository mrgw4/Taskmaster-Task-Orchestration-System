package com.taskmaster.conductor.persistence;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcJobRequirementRepositoryTest {
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final JdbcJobRequirementRepository repository =
        new JdbcJobRequirementRepository(jdbcTemplate);

    @Test
    void addForwardsMandatoryFalse() {
        repository.add(new JobRequirement(
            "resize_image",
            "record_count",
            "integer",
            false
        ));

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

        when(jdbcTemplate.query(
            anyString(),
            any(RowMapper.class),
            eq("resize_image")
        )).thenReturn(expected);

        List<JobRequirement> result =
            repository.findAllByJobName("resize_image");

        assertEquals(expected, result);
    }
}
