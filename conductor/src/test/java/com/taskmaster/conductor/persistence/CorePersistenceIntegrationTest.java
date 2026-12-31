package com.taskmaster.conductor.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
@Testcontainers
@SpringBootTest
@Transactional
class CorePersistenceIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");

    @SuppressWarnings("rawtypes")
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("taskmaster_test")
            .withUsername("taskmaster")
            .withPassword("taskmaster");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JobRequirementRepository jobRequirementRepository;

    @Test
    void flywayAppliesV1AndRecordsItInHistory() {
        Integer migrated = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = true",
                Integer.class);

        assertEquals(1, migrated);
    }

    @Test
    void allFiveExpectedTablesExist() {
        Integer tableCount = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.tables
                        WHERE table_schema = 'public'
                          AND table_name IN (
                              'jobs',
                              'job_requirements',
                              'requests',
                              'assignments',
                              'workers'
                          )
                        """,
                Integer.class);

        assertEquals(5, tableCount);
    }

    @Test
    void jsonbColumnsUseJsonbType() {
        Integer jsonbColumnCount = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.columns
                        WHERE table_schema = 'public'
                          AND (
                              (table_name = 'requests'
                               AND column_name IN ('requirements', 'original_request'))
                              OR
                              (table_name = 'assignments'
                               AND column_name IN ('result_payload', 'failure_information'))
                          )
                          AND data_type = 'jsonb'
                        """,
                Integer.class);

        assertEquals(4, jsonbColumnCount);
    }

    @Test
    void requestStatusConstraintRejectsInvalidStatus() {
        insertJob("invalid_request_status");

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                """
                        INSERT INTO requests (
                            request_id,
                            job_name,
                            requirements,
                            original_request,
                            status,
                            created_at
                        )
                        VALUES (?, ?, '{}'::jsonb, '{}'::jsonb, 'INVALID', ?)
                        """,
                "invalid_request_status",
                "invalid_request_status",
                Timestamp.from(NOW)));
    }

    @Test
    void assignmentStatusConstraintRejectsInvalidStatus() {
        insertJob("invalid_assignment_status");
        insertWorker("invalid_assignment_status_worker");
        insertRequest("invalid_assignment_status_request", "invalid_assignment_status");

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                """
                        INSERT INTO assignments (
                            request_id,
                            assignment_id,
                            assignment_number,
                            worker_id,
                            status,
                            assigned_at
                        )
                        VALUES (?, ?, ?, ?, 'INVALID', ?)
                        """,
                "invalid_assignment_status_request",
                "invalid_assignment_status_request_1",
                1,
                "invalid_assignment_status_worker",
                Timestamp.from(NOW)));
    }

    @Test
    void assignmentIdFormatConstraintRejectsMismatch() {
        insertJob("assignment_id_format");
        insertWorker("assignment_id_format_worker");
        insertRequest("assignment_id_format_request", "assignment_id_format");

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                """
                        INSERT INTO assignments (
                            request_id,
                            assignment_id,
                            assignment_number,
                            worker_id,
                            status,
                            assigned_at
                        )
                        VALUES (?, ?, ?, ?, 'RUNNING', ?)
                        """,
                "assignment_id_format_request",
                "assignment_id_format_request_99",
                1,
                "assignment_id_format_worker",
                Timestamp.from(NOW)));
    }

    @Test
    void assignmentNumberConstraintIsCataloguedAndDuplicateInsertRejected() {
        insertJob("assignment_number_unique");
        insertWorker("assignment_number_unique_worker");
        insertRequest("assignment_number_unique_request", "assignment_number_unique");
        insertAssignment(
                "assignment_number_unique_request",
                "assignment_number_unique_request_1",
                1,
                "assignment_number_unique_worker");

        Boolean requestNumberConstraintExists = jdbcTemplate.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM pg_constraint
                            WHERE conname = 'assignments_request_number_key'
                              AND contype = 'u'
                        )
                        """,
                Boolean.class);

        assertTrue(requestNumberConstraintExists);

        // Under the approved Assignment ID format, the same Request and assignment
        // number necessarily produce the same Assignment ID. This duplicate insert
        // therefore cannot independently isolate the composite unique constraint;
        // the primary key also rejects it. The catalog assertion above verifies that
        // the composite unique constraint exists.
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                """
                        INSERT INTO assignments (
                            request_id,
                            assignment_id,
                            assignment_number,
                            worker_id,
                            status,
                            assigned_at
                        )
                        VALUES (?, ?, ?, ?, 'RUNNING', ?)
                        """,
                "assignment_number_unique_request",
                "assignment_number_unique_request_1",
                1,
                "assignment_number_unique_worker",
                Timestamp.from(NOW)));
    }

    @Test
    void activeWorkerKeyHashMustBeUnique() {
        byte[] sharedHash = new byte[32];
        insertWorker("active_key_unique_a", sharedHash);

        assertThrows(DataIntegrityViolationException.class, () -> insertWorker("active_key_unique_b", new byte[32]));
    }

    @Test
    void duplicateJobRequirementIsRejected() {
        insertJob("duplicate_requirement");
        insertJobRequirement("duplicate_requirement", "record_count", "integer", true);

        assertThrows(DataIntegrityViolationException.class,
                () -> insertJobRequirement("duplicate_requirement", "record_count", "integer", false));
    }

    @Test
    void jobRequirementCannotReferenceNonexistentJob() {
        assertThrows(DataIntegrityViolationException.class,
                () -> insertJobRequirement("missing_job", "record_count", "integer", true));
    }

    @Test
    void authoritativeAssignmentMustBelongToSameRequest() {
        insertJob("authoritative_assignment");
        insertWorker("authoritative_assignment_worker");
        insertRequest("authoritative_assignment_request_a", "authoritative_assignment");
        insertRequest("authoritative_assignment_request_b", "authoritative_assignment");
        insertAssignment(
                "authoritative_assignment_request_b",
                "authoritative_assignment_request_b_1",
                1,
                "authoritative_assignment_worker");

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                """
                        UPDATE requests
                        SET authoritative_assignment_id = ?
                        WHERE request_id = ?
                        """,
                "authoritative_assignment_request_b_1",
                "authoritative_assignment_request_a"));
    }

    @Test
    void workerKeyHashMustBeExactly32Bytes() {
        assertThrows(DataIntegrityViolationException.class, () -> insertWorker("short_key_worker", new byte[31]));
    }

    @Test
    void workerKeyHashWithoutExpiryIsRejected() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                """
                        INSERT INTO workers (
                            worker_id,
                            active_key_hash,
                            active_key_expiry,
                            created_at,
                            last_seen_at
                        )
                        VALUES (?, ?, NULL, ?, ?)
                        """,
                "hash_without_expiry_worker",
                new byte[32],
                Timestamp.from(NOW),
                Timestamp.from(NOW)));
    }

    @Test
    void workerExpiryWithoutKeyHashIsRejected() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                """
                        INSERT INTO workers (
                            worker_id,
                            active_key_hash,
                            active_key_expiry,
                            created_at,
                            last_seen_at
                        )
                        VALUES (?, NULL, ?, ?, ?)
                        """,
                "expiry_without_hash_worker",
                Timestamp.from(NOW.plusSeconds(3600)),
                Timestamp.from(NOW),
                Timestamp.from(NOW)));
    }

    @Test
    void removedWorkerCannotRetainActiveKey() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                """
                        INSERT INTO workers (
                            worker_id,
                            active_key_hash,
                            active_key_expiry,
                            created_at,
                            last_seen_at,
                            removed_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                "removed_with_key_worker",
                new byte[32],
                Timestamp.from(NOW.plusSeconds(3600)),
                Timestamp.from(NOW),
                Timestamp.from(NOW),
                Timestamp.from(NOW)));
    }

    @Test
    void referencedJobCannotBeDeleted() {
        insertJob("delete_referenced_job");
        insertRequest("delete_referenced_job_request", "delete_referenced_job");

        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("DELETE FROM jobs WHERE job_name = ?", "delete_referenced_job"));
    }

    @Test
    void referencedRequestCannotBeDeleted() {
        insertJob("delete_referenced_request");
        insertWorker("delete_referenced_request_worker");
        insertRequest("delete_referenced_request_request", "delete_referenced_request");
        insertAssignment(
                "delete_referenced_request_request",
                "delete_referenced_request_request_1",
                1,
                "delete_referenced_request_worker");

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "DELETE FROM requests WHERE request_id = ?",
                "delete_referenced_request_request"));
    }

    @Test
    void referencedWorkerCannotBeDeleted() {
        insertJob("delete_referenced_worker");
        insertWorker("delete_referenced_worker");
        insertRequest("delete_referenced_worker_request", "delete_referenced_worker");
        insertAssignment(
                "delete_referenced_worker_request",
                "delete_referenced_worker_request_1",
                1,
                "delete_referenced_worker");

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "DELETE FROM workers WHERE worker_id = ?",
                "delete_referenced_worker"));
    }

    @Test
    void jobCreationAndRetrievalPreservesNullableDescription() {
        jobRepository.create(new Job("nullable_description", null));

        assertEquals(
                Optional.of(new Job("nullable_description", null)),
                jobRepository.findByName("nullable_description"));
    }

    @Test
    void jobCreationAndRetrievalPreservesNonNullDescription() {
        jobRepository.create(new Job("non_null_description", "Description"));

        assertEquals(
                Optional.of(new Job("non_null_description", "Description")),
                jobRepository.findByName("non_null_description"));
    }

    @Test
    void missingJobReturnsEmpty() {
        assertEquals(
                Optional.empty(),
                jobRepository.findByName("missing_job"));
    }

    @Test
    void jobListingIsOrderedByJobName() {
        jobRepository.create(new Job("zeta", null));
        jobRepository.create(new Job("alpha", null));

        assertEquals(
                List.of(
                        new Job("alpha", null),
                        new Job("zeta", null)),
                jobRepository.findAll());
    }

    @Test
    void duplicateJobIsRejected() {
        jobRepository.create(new Job("duplicate_job", null));

        assertThrows(DuplicateKeyException.class, () -> jobRepository.create(new Job("duplicate_job", "Replacement")));
    }

    @Test
    void requirementInsertionAndRetrievalPreservesMandatoryValues() {
        jobRepository.create(new Job("requirement_values", null));
        jobRequirementRepository.add(
                new JobRequirement("requirement_values", "height", "integer", true));
        jobRequirementRepository.add(
                new JobRequirement("requirement_values", "width", "integer", false));

        assertEquals(
                List.of(
                        new JobRequirement("requirement_values", "height", "integer", true),
                        new JobRequirement("requirement_values", "width", "integer", false)),
                jobRequirementRepository.findAllByJobName("requirement_values"));
    }

    @Test
    void sameRequirementNameIsAllowedInDifferentJobs() {
        jobRepository.create(new Job("requirement_job_a", null));
        jobRepository.create(new Job("requirement_job_b", null));
        jobRequirementRepository.add(
                new JobRequirement("requirement_job_a", "record_count", "integer", true));
        jobRequirementRepository.add(
                new JobRequirement("requirement_job_b", "record_count", "integer", false));

        assertEquals(
                List.of(
                        new JobRequirement("requirement_job_a", "record_count", "integer", true)),
                jobRequirementRepository.findAllByJobName("requirement_job_a"));
        assertEquals(
                List.of(
                        new JobRequirement("requirement_job_b", "record_count", "integer", false)),
                jobRequirementRepository.findAllByJobName("requirement_job_b"));
    }

    @Test
    void duplicateRequirementIsRejectedByRepository() {
        jobRepository.create(new Job("duplicate_requirement_repository", null));
        jobRequirementRepository.add(
                new JobRequirement(
                        "duplicate_requirement_repository",
                        "record_count",
                        "integer",
                        true));

        assertThrows(DuplicateKeyException.class, () -> jobRequirementRepository.add(
                new JobRequirement(
                        "duplicate_requirement_repository",
                        "record_count",
                        "integer",
                        false)));
    }

    @Test
    void requirementForNonexistentJobIsRejectedByRepository() {
        assertThrows(DataIntegrityViolationException.class, () -> jobRequirementRepository.add(
                new JobRequirement("missing_job", "record_count", "integer", true)));
    }

    @Test
    void emptyRequirementListIsReturned() {
        jobRepository.create(new Job("empty_requirements", null));

        assertEquals(
                List.of(),
                jobRequirementRepository.findAllByJobName("empty_requirements"));
    }

    private void insertJob(String jobName) {
        jdbcTemplate.update(
                "INSERT INTO jobs (job_name, description) VALUES (?, NULL)",
                jobName);
    }

    private void insertJobRequirement(
            String jobName,
            String requirementName,
            String requirementType,
            boolean mandatory) {
        jdbcTemplate.update(
                """
                        INSERT INTO job_requirements (
                            job_name,
                            requirement_name,
                            requirement_type,
                            mandatory
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                jobName,
                requirementName,
                requirementType,
                mandatory);
    }

    private void insertWorker(String workerId) {
        insertWorker(workerId, new byte[32]);
    }

    private void insertWorker(String workerId, byte[] keyHash) {
        byte[] hash = Arrays.copyOf(keyHash, keyHash.length);
        jdbcTemplate.update(
                """
                        INSERT INTO workers (
                            worker_id,
                            active_key_hash,
                            active_key_expiry,
                            created_at,
                            last_seen_at
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                workerId,
                hash,
                Timestamp.from(NOW.plusSeconds(3600)),
                Timestamp.from(NOW),
                Timestamp.from(NOW));
    }

    private void insertRequest(String requestId, String jobName) {
        jdbcTemplate.update(
                """
                        INSERT INTO requests (
                            request_id,
                            job_name,
                            requirements,
                            original_request,
                            status,
                            created_at
                        )
                        VALUES (?, ?, '{}'::jsonb, '{}'::jsonb, 'QUEUED', ?)
                        """,
                requestId,
                jobName,
                Timestamp.from(NOW));
    }

    private void insertAssignment(
            String requestId,
            String assignmentId,
            int assignmentNumber,
            String workerId) {
        jdbcTemplate.update(
                """
                        INSERT INTO assignments (
                            request_id,
                            assignment_id,
                            assignment_number,
                            worker_id,
                            status,
                            assigned_at
                        )
                        VALUES (?, ?, ?, ?, 'RUNNING', ?)
                        """,
                requestId,
                assignmentId,
                assignmentNumber,
                workerId,
                Timestamp.from(NOW));
    }
}
