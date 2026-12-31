package com.taskmaster.conductor.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import com.taskmaster.conductor.queue.InMemoryRequestQueue;
import com.taskmaster.conductor.queue.RequestQueueRestorer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("integration")
@Testcontainers
@SpringBootTest
@Transactional
class CorePersistenceIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    @SuppressWarnings("resource")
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

    @Autowired
    private WorkerRepository workerRepository;

    @Autowired
    private AssignmentRepository assignmentRepository;

    @Autowired
    private RequestRepository requestRepository;

    @Autowired
    private InMemoryRequestQueue requestQueue;

    @Autowired
    private RequestQueueRestorer requestQueueRestorer;

    @Test
    void flywayAppliesV1AndRecordsItInHistory() {
        Integer migrated = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = true",
            Integer.class
        );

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
            Integer.class
        );

        assertEquals(5, tableCount);
    }

    @Test
    void jsonbColumnsUseJsonbType() {
        Integer jsonbColumnCount = jdbcTemplate.queryForObject("""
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
            """, Integer.class);

        assertEquals(4, jsonbColumnCount);
    }

    @Test
    void requestStatusConstraintRejectsInvalidStatus() {
        insertJob("invalid_request_status");

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
            INSERT INTO requests (
                request_id,
                job_name,
                requirements,
                original_request,
                status,
                created_at
            )
            VALUES (?, ?, '{}'::jsonb, '{}'::jsonb, 'INVALID', ?)
            """, "invalid_request_status", "invalid_request_status", Timestamp.from(NOW)));
    }

    @Test
    void assignmentStatusConstraintRejectsInvalidStatus() {
        insertJob("invalid_assignment_status");
        insertWorker("invalid_assignment_status_worker");
        insertRequest("invalid_assignment_status_request", "invalid_assignment_status");

        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbcTemplate.update(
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
                Timestamp.from(NOW)
            )
        );
    }

    @Test
    void assignmentIdFormatConstraintRejectsMismatch() {
        insertJob("assignment_id_format");
        insertWorker("assignment_id_format_worker");
        insertRequest("assignment_id_format_request", "assignment_id_format");

        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbcTemplate.update(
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
                Timestamp.from(NOW)
            )
        );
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
            "assignment_number_unique_worker"
        );

        Boolean requestNumberConstraintExists = jdbcTemplate.queryForObject("""
            SELECT EXISTS (
                SELECT 1
                FROM pg_constraint
                WHERE conname = 'assignments_request_number_key'
                  AND contype = 'u'
            )
            """, Boolean.class);

        assertTrue(requestNumberConstraintExists);

        // Under the approved Assignment ID format, the same Request and assignment
        // number necessarily produce the same Assignment ID. This duplicate insert
        // therefore cannot independently isolate the composite unique constraint;
        // the primary key also rejects it. The catalog assertion above verifies that
        // the composite unique constraint exists.
        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbcTemplate.update(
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
                Timestamp.from(NOW)
            )
        );
    }

    @Test
    void activeWorkerKeyHashMustBeUnique() {
        workerRepository
            .create(new Worker("active_key_unique_a", new byte[32], NOW.plusSeconds(3600), null, NOW, NOW, null));

        assertThrows(
            DuplicateKeyException.class,
            () -> workerRepository
                .create(new Worker("active_key_unique_b", new byte[32], NOW.plusSeconds(3600), null, NOW, NOW, null))
        );
    }

    @Test
    void duplicateJobRequirementIsRejected() {
        insertJob("duplicate_requirement");
        insertJobRequirement("duplicate_requirement", "record_count", "integer", true);

        assertThrows(
            DataIntegrityViolationException.class,
            () -> insertJobRequirement("duplicate_requirement", "record_count", "integer", false)
        );
    }

    @Test
    void jobRequirementCannotReferenceNonexistentJob() {
        assertThrows(
            DataIntegrityViolationException.class,
            () -> insertJobRequirement("missing_job", "record_count", "integer", true)
        );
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
            "authoritative_assignment_worker"
        );

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
            UPDATE requests
            SET authoritative_assignment_id = ?
            WHERE request_id = ?
            """, "authoritative_assignment_request_b_1", "authoritative_assignment_request_a"));
    }

    @Test
    void workerKeyHashMustBeExactly32Bytes() {
        assertThrows(DataIntegrityViolationException.class, () -> insertWorker("short_key_worker", new byte[31]));
    }

    @Test
    void workerKeyHashWithoutExpiryIsRejected() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
            INSERT INTO workers (
                worker_id,
                active_key_hash,
                active_key_expiry,
                created_at,
                last_seen_at
            )
            VALUES (?, ?, NULL, ?, ?)
            """, "hash_without_expiry_worker", new byte[32], Timestamp.from(NOW), Timestamp.from(NOW)));
    }

    @Test
    void workerExpiryWithoutKeyHashIsRejected() {
        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbcTemplate.update(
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
                Timestamp.from(NOW)
            )
        );
    }

    @Test
    void removedWorkerCannotRetainActiveKey() {
        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbcTemplate.update(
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
                Timestamp.from(NOW)
            )
        );
    }

    @Test
    void referencedJobCannotBeDeleted() {
        insertJob("delete_referenced_job");
        insertRequest("delete_referenced_job_request", "delete_referenced_job");

        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbcTemplate.update("DELETE FROM jobs WHERE job_name = ?", "delete_referenced_job")
        );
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
            "delete_referenced_request_worker"
        );

        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbcTemplate.update("DELETE FROM requests WHERE request_id = ?", "delete_referenced_request_request")
        );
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
            "delete_referenced_worker"
        );

        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbcTemplate.update("DELETE FROM workers WHERE worker_id = ?", "delete_referenced_worker")
        );
    }

    @Test
    void jobCreationAndRetrievalPreservesNullableDescription() {
        jobRepository.create(new Job("nullable_description", null));

        assertEquals(
            Optional.of(new Job("nullable_description", null)),
            jobRepository.findByName("nullable_description")
        );
    }

    @Test
    void jobCreationAndRetrievalPreservesNonNullDescription() {
        jobRepository.create(new Job("non_null_description", "Description"));

        assertEquals(
            Optional.of(new Job("non_null_description", "Description")),
            jobRepository.findByName("non_null_description")
        );
    }

    @Test
    void missingJobReturnsEmpty() {
        assertEquals(Optional.empty(), jobRepository.findByName("missing_job"));
    }

    @Test
    void jobListingIsOrderedByJobName() {
        jobRepository.create(new Job("zeta", null));
        jobRepository.create(new Job("alpha", null));

        assertEquals(List.of(new Job("alpha", null), new Job("zeta", null)), jobRepository.findAll());
    }

    @Test
    void duplicateJobIsRejected() {
        jobRepository.create(new Job("duplicate_job", null));

        assertThrows(DuplicateKeyException.class, () -> jobRepository.create(new Job("duplicate_job", "Replacement")));
    }

    @Test
    void requirementInsertionAndRetrievalPreservesMandatoryValues() {
        jobRepository.create(new Job("requirement_values", null));
        jobRequirementRepository.add(new JobRequirement("requirement_values", "height", "integer", true));
        jobRequirementRepository.add(new JobRequirement("requirement_values", "width", "integer", false));

        assertEquals(
            List.of(
                new JobRequirement("requirement_values", "height", "integer", true),
                new JobRequirement("requirement_values", "width", "integer", false)
            ),
            jobRequirementRepository.findAllByJobName("requirement_values")
        );
    }

    @Test
    void sameRequirementNameIsAllowedInDifferentJobs() {
        jobRepository.create(new Job("requirement_job_a", null));
        jobRepository.create(new Job("requirement_job_b", null));
        jobRequirementRepository.add(new JobRequirement("requirement_job_a", "record_count", "integer", true));
        jobRequirementRepository.add(new JobRequirement("requirement_job_b", "record_count", "integer", false));

        assertEquals(
            List.of(new JobRequirement("requirement_job_a", "record_count", "integer", true)),
            jobRequirementRepository.findAllByJobName("requirement_job_a")
        );
        assertEquals(
            List.of(new JobRequirement("requirement_job_b", "record_count", "integer", false)),
            jobRequirementRepository.findAllByJobName("requirement_job_b")
        );
    }

    @Test
    void duplicateRequirementIsRejectedByRepository() {
        jobRepository.create(new Job("duplicate_requirement_repository", null));
        jobRequirementRepository
            .add(new JobRequirement("duplicate_requirement_repository", "record_count", "integer", true));

        assertThrows(
            DuplicateKeyException.class,
            () -> jobRequirementRepository
                .add(new JobRequirement("duplicate_requirement_repository", "record_count", "integer", false))
        );
    }

    @Test
    void requirementForNonexistentJobIsRejectedByRepository() {
        assertThrows(
            DataIntegrityViolationException.class,
            () -> jobRequirementRepository.add(new JobRequirement("missing_job", "record_count", "integer", true))
        );
    }

    @Test
    void emptyRequirementListIsReturned() {
        jobRepository.create(new Job("empty_requirements", null));

        assertEquals(List.of(), jobRequirementRepository.findAllByJobName("empty_requirements"));
    }

    @Test
    void requestCreationAndRetrievalPreservesJsonAndNullableFields() {
        jobRepository.create(new Job("request_repository", null));
        JsonNode requirements = JSON_MAPPER.readTree("{\"record_count\":10}");
        JsonNode originalRequest = JSON_MAPPER.readTree("{\"jobName\":\"request_repository\"}");
        Request request = new Request(
            "request_repository_request",
            "request_repository",
            requirements,
            originalRequest,
            "QUEUED",
            null,
            NOW,
            null,
            null,
            null,
            1
        );

        requestRepository.create(request);

        Request stored = requestRepository.findById("request_repository_request").orElseThrow();
        assertEquals(request, stored);
        assertNull(stored.failureReason());
        assertNull(stored.startedAt());
        assertNull(stored.finishedAt());
        assertNull(stored.authoritativeAssignmentId());
    }

    @Test
    void duplicateRequestIsRejected() {
        jobRepository.create(new Job("duplicate_request", null));
        requestRepository.create(
            request(
                "duplicate_request",
                "duplicate_request",
                "QUEUED",
                NOW
            )
        );

        assertThrows(
            DuplicateKeyException.class,
            () -> requestRepository.create(
                request(
                    "duplicate_request",
                    "duplicate_request",
                    "QUEUED",
                    NOW.plusSeconds(10)
                )
            )
        );
    }

    @Test
    void requestForNonexistentJobIsRejected() {
        assertThrows(
            DataIntegrityViolationException.class,
            () -> requestRepository.create(
                request(
                    "missing_job_request",
                    "missing_job",
                    "QUEUED",
                    NOW
                )
            )
        );
    }

    @Test
    void invalidRequestStatusIsRejected() {
        jobRepository.create(new Job("invalid_request_repository", null));

        assertThrows(
            DataIntegrityViolationException.class,
            () -> requestRepository.create(
                request(
                    "invalid_request_repository",
                    "invalid_request_repository",
                    "INVALID",
                    NOW
                )
            )
        );
    }

    @Test
    void queuedRequestsAreRetrievedInCreationOrder() {
        jobRepository.create(new Job("queued_request_order", null));
        requestRepository.create(
            request(
                "queued_later",
                "queued_request_order",
                "QUEUED",
                NOW.plusSeconds(20)
            )
        );
        requestRepository.create(
            request(
                "queued_first",
                "queued_request_order",
                "QUEUED",
                NOW
            )
        );

        assertEquals(
            List.of("queued_first", "queued_later"),
            requestRepository.findQueuedInCreationOrder()
                .stream()
                .map(Request::requestId)
                .toList()
        );
    }

    @Test
    void activeRequestsAreRetrievedInCreationOrder() {
        jobRepository.create(new Job("active_request_order", null));
        requestRepository.create(
            request(
                "active_later",
                "active_request_order",
                "RUNNING",
                NOW.plusSeconds(20)
            )
        );
        requestRepository.create(
            request(
                "active_first",
                "active_request_order",
                "QUEUED",
                NOW
            )
        );
        requestRepository.create(
            request(
                "terminal_request",
                "active_request_order",
                "SUCCEEDED",
                NOW.plusSeconds(30)
            )
        );

        assertEquals(
            List.of("active_first", "active_later"),
            requestRepository.findActiveInCreationOrder()
                .stream()
                .map(Request::requestId)
                .toList()
        );
    }

    @Test
    void runningWithOutstandingAssignmentQueryReturnsOnlyOutstandingRunningRequests() {
        jobRepository.create(new Job("outstanding_request", null));
        insertWorker("outstanding_request_worker");
        requestRepository.create(
            request(
                "outstanding_request",
                "outstanding_request",
                "RUNNING",
                NOW
            )
        );
        assignmentRepository.create(
            "outstanding_request",
            "outstanding_request_worker",
            NOW.plusSeconds(10)
        );
        requestRepository.create(
            request(
                "running_without_assignment",
                "outstanding_request",
                "RUNNING",
                NOW.plusSeconds(20)
            )
        );

        assertEquals(
            List.of("outstanding_request"),
            requestRepository
                .findRunningWithOutstandingAssignmentInCreationOrder()
                .stream()
                .map(Request::requestId)
                .toList()
        );
    }

    @Test
    void lifecycleUpdateExplicitlyReplacesNullableFields() {
        jobRepository.create(new Job("lifecycle_request", null));
        requestRepository.create(
            request(
                "lifecycle_request",
                "lifecycle_request",
                "QUEUED",
                NOW
            )
        );

        assertTrue(
            requestRepository.updateLifecycle(
                "lifecycle_request",
                "RUNNING",
                "temporary",
                NOW.plusSeconds(10),
                null
            )
        );
        assertTrue(
            requestRepository.updateLifecycle(
                "lifecycle_request",
                "FAILED",
                null,
                null,
                NOW.plusSeconds(20)
            )
        );

        Request stored = requestRepository.findById("lifecycle_request").orElseThrow();
        assertEquals("FAILED", stored.status());
        assertNull(stored.failureReason());
        assertNull(stored.startedAt());
        assertEquals(NOW.plusSeconds(20), stored.finishedAt());

        Long nextNumber = jdbcTemplate.queryForObject(
            "SELECT next_assignment_number FROM requests WHERE request_id = ?",
            Long.class,
            "lifecycle_request"
        );
        assertEquals(1L, nextNumber);
    }

    @Test
    void authoritativeAssignmentMustBelongToSameRequestThroughRepository() {
        jobRepository.create(new Job("authoritative_repository", null));
        insertWorker("authoritative_repository_worker");
        requestRepository.create(
            request(
                "authoritative_request_a",
                "authoritative_repository",
                "QUEUED",
                NOW
            )
        );
        requestRepository.create(
            request(
                "authoritative_request_b",
                "authoritative_repository",
                "QUEUED",
                NOW.plusSeconds(10)
            )
        );
        Assignment assignment = assignmentRepository.create(
            "authoritative_request_b",
            "authoritative_repository_worker",
            NOW.plusSeconds(20)
        );

        assertThrows(
            DataIntegrityViolationException.class,
            () -> requestRepository.updateAuthoritativeAssignment(
                "authoritative_request_a",
                assignment.assignmentId()
            )
        );
    }

    @Test
    void authoritativeAssignmentUpdateAndClearAreSupported() {
        jobRepository.create(new Job("authoritative_clear", null));
        insertWorker("authoritative_clear_worker");
        requestRepository.create(
            request(
                "authoritative_clear_request",
                "authoritative_clear",
                "QUEUED",
                NOW
            )
        );
        Assignment assignment = assignmentRepository.create(
            "authoritative_clear_request",
            "authoritative_clear_worker",
            NOW.plusSeconds(10)
        );

        assertTrue(
            requestRepository.updateAuthoritativeAssignment(
                "authoritative_clear_request",
                assignment.assignmentId()
            )
        );
        assertEquals(
            assignment.assignmentId(),
            requestRepository.findById("authoritative_clear_request")
                .orElseThrow()
                .authoritativeAssignmentId()
        );
        assertTrue(
            requestRepository.updateAuthoritativeAssignment(
                "authoritative_clear_request",
                null
            )
        );
        assertNull(
            requestRepository.findById("authoritative_clear_request")
                .orElseThrow()
                .authoritativeAssignmentId()
        );
    }

    @Test
    void missingLifecycleAndAuthoritativeUpdatesReturnFalse() {
        assertFalse(
            requestRepository.updateLifecycle(
                "missing_request",
                "RUNNING",
                null,
                NOW,
                null
            )
        );
        assertFalse(
            requestRepository.updateAuthoritativeAssignment(
                "missing_request",
                "missing_assignment"
            )
        );
    }

    @Test
    void assignmentCreationGeneratesSequenceAndPersistsCounter() {
        insertJob("assignment_sequence");
        insertWorker("assignment_sequence_worker");
        insertRequest("assignment_sequence_request", "assignment_sequence");

        Assignment first = assignmentRepository.create(
            "assignment_sequence_request",
            "assignment_sequence_worker",
            NOW
        );
        Assignment second = assignmentRepository.create(
            "assignment_sequence_request",
            "assignment_sequence_worker",
            NOW.plusSeconds(10)
        );

        assertEquals("assignment_sequence_request_1", first.assignmentId());
        assertEquals("assignment_sequence_request_2", second.assignmentId());
        assertEquals("RUNNING", first.status());
        assertEquals("RUNNING", second.status());

        Long nextNumber = jdbcTemplate.queryForObject(
            "SELECT next_assignment_number FROM requests WHERE request_id = ?",
            Long.class,
            "assignment_sequence_request"
        );
        assertEquals(3L, nextNumber);
    }

    @Test
    void assignmentCreationForMissingRequestIsRejected() {
        assertThrows(
            EmptyResultDataAccessException.class,
            () -> assignmentRepository.create(
                "missing_assignment_request",
                "missing_assignment_worker",
                NOW
            )
        );
    }

    @Test
    void assignmentCreationForMissingWorkerIsRejected() {
        insertJob("missing_assignment_worker");
        insertRequest("missing_assignment_worker_request", "missing_assignment_worker");

        assertThrows(
            DataIntegrityViolationException.class,
            () -> assignmentRepository.create(
                "missing_assignment_worker_request",
                "missing_assignment_worker",
                NOW
            )
        );
    }

    @Test
    void missingAssignmentReturnsEmpty() {
        assertEquals(
            Optional.empty(),
            assignmentRepository.findById("missing_assignment")
        );
    }

    @Test
    void requestAndWorkerHistoryUseDeterministicOrdering() {
        insertJob("assignment_history");
        insertWorker("assignment_history_worker");
        insertRequest("assignment_history_request", "assignment_history");

        Assignment first = assignmentRepository.create(
            "assignment_history_request",
            "assignment_history_worker",
            NOW
        );
        Assignment second = assignmentRepository.create(
            "assignment_history_request",
            "assignment_history_worker",
            NOW.plusSeconds(10)
        );
        Assignment third = assignmentRepository.create(
            "assignment_history_request",
            "assignment_history_worker",
            NOW.plusSeconds(20)
        );

        assertEquals(
            List.of(first.assignmentId(), second.assignmentId(), third.assignmentId()),
            assignmentRepository.findAllByRequestId("assignment_history_request")
                .stream()
                .map(assignment -> assignment.assignmentId())
                .toList()
        );
        assertEquals(
            List.of(first.assignmentId(), second.assignmentId(), third.assignmentId()),
            assignmentRepository.findAllByWorkerId("assignment_history_worker")
                .stream()
                .map(assignment -> assignment.assignmentId())
                .toList()
        );
    }

    @Test
    void successfulOutcomeIsRecordedAndFailureIsNull() {
        insertJob("assignment_success");
        insertWorker("assignment_success_worker");
        insertRequest("assignment_success_request", "assignment_success");
        Assignment assignment = assignmentRepository.create(
            "assignment_success_request",
            "assignment_success_worker",
            NOW
        );
        JsonNode payload = JSON_MAPPER.readTree("{\"value\":1}");

        assertTrue(
            assignmentRepository.recordSuccess(
                assignment.assignmentId(),
                payload,
                NOW.plusSeconds(10)
            )
        );

        Assignment stored = assignmentRepository.findById(assignment.assignmentId()).orElseThrow();
        assertEquals("SUCCEEDED", stored.status());
        assertEquals(payload, stored.resultPayload());
        assertNull(stored.failureInformation());
        assertEquals(NOW.plusSeconds(10), stored.finishedAt());
    }

    @Test
    void failedOutcomeIsRecordedAndResultIsNull() {
        insertJob("assignment_failure");
        insertWorker("assignment_failure_worker");
        insertRequest("assignment_failure_request", "assignment_failure");
        Assignment assignment = assignmentRepository.create(
            "assignment_failure_request",
            "assignment_failure_worker",
            NOW
        );
        JsonNode failure = JSON_MAPPER.readTree("{\"reason\":\"failed\"}");

        assertTrue(
            assignmentRepository.recordFailure(
                assignment.assignmentId(),
                failure,
                NOW.plusSeconds(10)
            )
        );

        Assignment stored = assignmentRepository.findById(assignment.assignmentId()).orElseThrow();
        assertEquals("FAILED", stored.status());
        assertNull(stored.resultPayload());
        assertEquals(failure, stored.failureInformation());
        assertEquals(NOW.plusSeconds(10), stored.finishedAt());
    }

    @Test
    void nullResultAndFailurePayloadsArePreserved() {
        insertJob("assignment_null_payload");
        insertWorker("assignment_null_payload_worker");
        insertRequest("assignment_null_payload_request", "assignment_null_payload");
        Assignment success = assignmentRepository.create(
            "assignment_null_payload_request",
            "assignment_null_payload_worker",
            NOW
        );
        assertTrue(
            assignmentRepository.recordSuccess(
                success.assignmentId(),
                null,
                NOW.plusSeconds(10)
            )
        );
        assertNull(assignmentRepository.findById(success.assignmentId()).orElseThrow().resultPayload());

        Assignment failure = assignmentRepository.create(
            "assignment_null_payload_request",
            "assignment_null_payload_worker",
            NOW.plusSeconds(20)
        );
        assertTrue(
            assignmentRepository.recordFailure(
                failure.assignmentId(),
                null,
                NOW.plusSeconds(30)
            )
        );
        assertNull(assignmentRepository.findById(failure.assignmentId()).orElseThrow().failureInformation());
    }

    @Test
    void cancellationClearsPayloadsAndTerminalOutcomeCannotBeOverwritten() {
        insertJob("assignment_cancellation");
        insertWorker("assignment_cancellation_worker");
        insertRequest("assignment_cancellation_request", "assignment_cancellation");
        Assignment assignment = assignmentRepository.create(
            "assignment_cancellation_request",
            "assignment_cancellation_worker",
            NOW
        );

        assertTrue(
            assignmentRepository.cancel(
                assignment.assignmentId(),
                NOW.plusSeconds(10)
            )
        );
        assertFalse(
            assignmentRepository.recordFailure(
                assignment.assignmentId(),
                JSON_MAPPER.readTree("{\"reason\":\"late\"}"),
                NOW.plusSeconds(20)
            )
        );
        assertFalse(
            assignmentRepository.recordSuccess(
                assignment.assignmentId(),
                JSON_MAPPER.readTree("{\"value\":2}"),
                NOW.plusSeconds(20)
            )
        );

        Assignment stored = assignmentRepository.findById(assignment.assignmentId()).orElseThrow();
        assertEquals("CANCELED", stored.status());
        assertNull(stored.resultPayload());
        assertNull(stored.failureInformation());
    }

    @Test
    void successfulTerminalOutcomeCannotBeOverwritten() {
        insertJob("assignment_terminal");
        insertWorker("assignment_terminal_worker");
        insertRequest("assignment_terminal_request", "assignment_terminal");
        Assignment assignment = assignmentRepository.create(
            "assignment_terminal_request",
            "assignment_terminal_worker",
            NOW
        );
        JsonNode payload = JSON_MAPPER.readTree("{\"value\":1}");

        assertTrue(
            assignmentRepository.recordSuccess(
                assignment.assignmentId(),
                payload,
                NOW.plusSeconds(10)
            )
        );
        assertFalse(
            assignmentRepository.recordFailure(
                assignment.assignmentId(),
                JSON_MAPPER.readTree("{\"reason\":\"late\"}"),
                NOW.plusSeconds(20)
            )
        );
        assertFalse(
            assignmentRepository.cancel(
                assignment.assignmentId(),
                NOW.plusSeconds(20)
            )
        );

        Assignment stored = assignmentRepository.findById(assignment.assignmentId()).orElseThrow();
        assertEquals("SUCCEEDED", stored.status());
        assertEquals(payload, stored.resultPayload());
        assertNull(stored.failureInformation());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedInsertionDoesNotConsumeSequenceNumber() {
        String requestId = "failed_insert_sequence_request";
        String workerId = "failed_insert_sequence_worker";
        String jobName = "failed_insert_sequence";

        try {
            insertJob(jobName);
            insertWorker(workerId);
            insertRequest(requestId, jobName);

            Assignment first = assignmentRepository.create(requestId, workerId, NOW);
            assertEquals(requestId + "_1", first.assignmentId());

            assertThrows(
                DataIntegrityViolationException.class,
                () -> assignmentRepository.create(requestId, "missing_worker", NOW.plusSeconds(10))
            );

            Assignment second = assignmentRepository.create(
                requestId,
                workerId,
                NOW.plusSeconds(20)
            );
            assertEquals(requestId + "_2", second.assignmentId());
        } finally {
            cleanupAssignmentData(requestId, workerId, jobName);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentCreationAllocatesDistinctSequenceNumbers() throws Exception {
        String requestId = "concurrent_sequence_request";
        String workerId = "concurrent_sequence_worker";
        String jobName = "concurrent_sequence";
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            insertJob(jobName);
            insertWorker(workerId);
            insertRequest(requestId, jobName);

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<Assignment> create = () -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return assignmentRepository.create(requestId, workerId, NOW);
            };

            Future<Assignment> firstFuture = executor.submit(create);
            Future<Assignment> secondFuture = executor.submit(create);
            ready.await(10, TimeUnit.SECONDS);
            start.countDown();

            Assignment first = firstFuture.get(10, TimeUnit.SECONDS);
            Assignment second = secondFuture.get(10, TimeUnit.SECONDS);

            assertEquals(
                Set.of(requestId + "_1", requestId + "_2"),
                Set.of(first.assignmentId(), second.assignmentId())
            );

            Long nextNumber = jdbcTemplate.queryForObject(
                "SELECT next_assignment_number FROM requests WHERE request_id = ?",
                Long.class,
                requestId
            );
            assertEquals(3L, nextNumber);
        } finally {
            executor.shutdownNow();
            cleanupAssignmentData(requestId, workerId, jobName);
        }
    }

    @Test
    void activeWorkerCreationAndRetrievalPreservesFields() {
        byte[] hash = new byte[32];
        hash[0] = 9;
        Worker worker = new Worker("active_worker", hash, NOW.plusSeconds(3600), "Worker A", NOW, NOW, null);

        workerRepository.create(worker);

        assertEquals(worker, workerRepository.findById("active_worker").orElseThrow());
    }

    @Test
    void nullableNameAndRemovedFieldsArePreserved() {
        Worker worker = new Worker("nullable_worker", new byte[32], NOW.plusSeconds(3600), null, NOW, NOW, null);

        workerRepository.create(worker);

        assertEquals(worker, workerRepository.findById("nullable_worker").orElseThrow());
    }

    @Test
    void createAcceptsSchemaValidRemovedWorker() {
        Worker removedWorker = new Worker("created_removed_worker", null, null, null, NOW, NOW, NOW.plusSeconds(40));

        workerRepository.create(removedWorker);

        assertEquals(removedWorker, workerRepository.findById("created_removed_worker").orElseThrow());
    }

    @Test
    void registrationTimestampsAreInitializedTogether() {
        Worker worker = new Worker(
            "registration_timestamps", new byte[32], NOW.plusSeconds(3600), null, NOW, NOW, null
        );

        workerRepository.create(worker);

        Worker stored = workerRepository.findById("registration_timestamps").orElseThrow();
        assertEquals(NOW, stored.createdAt());
        assertEquals(NOW, stored.lastSeenAt());
    }

    @Test
    void lastSeenUpdateDoesNotChangeCreatedAt() {
        Worker worker = new Worker("last_seen_worker", new byte[32], NOW.plusSeconds(3600), null, NOW, NOW, null);
        workerRepository.create(worker);

        Instant receiptTime = NOW.plusSeconds(30);
        assertTrue(workerRepository.updateLastSeenAt("last_seen_worker", receiptTime));

        Worker stored = workerRepository.findById("last_seen_worker").orElseThrow();
        assertEquals(NOW, stored.createdAt());
        assertEquals(receiptTime, stored.lastSeenAt());
    }

    @Test
    void keyReplacementUpdatesHashAndExpiryTogether() {
        byte[] originalHash = new byte[32];
        originalHash[0] = 1;
        workerRepository
            .create(new Worker("key_rotation_worker", originalHash, NOW.plusSeconds(3600), null, NOW, NOW, null));

        byte[] replacementHash = new byte[32];
        replacementHash[0] = 2;
        Instant replacementExpiry = NOW.plusSeconds(7200);

        assertTrue(workerRepository.replaceActiveKey("key_rotation_worker", replacementHash, replacementExpiry));

        Worker stored = workerRepository.findById("key_rotation_worker").orElseThrow();
        assertTrue(Arrays.equals(replacementHash, stored.activeKeyHash()));
        assertEquals(replacementExpiry, stored.activeKeyExpiry());
    }

    @Test
    void removalPreservesWorkerRowAndAssignmentReference() {
        insertJob("worker_removal");
        workerRepository
            .create(new Worker("removed_worker", new byte[32], NOW.plusSeconds(3600), null, NOW, NOW, null));
        insertRequest("removed_worker_request", "worker_removal");
        insertAssignment("removed_worker_request", "removed_worker_request_1", 1, "removed_worker");

        assertTrue(workerRepository.remove("removed_worker", NOW.plusSeconds(40)));

        Worker removed = workerRepository.findById("removed_worker").orElseThrow();
        assertEquals(NOW.plusSeconds(40), removed.removedAt());
        assertNull(removed.activeKeyHash());
        assertNull(removed.activeKeyExpiry());

        Integer assignmentReferences = jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM assignments
            WHERE worker_id = 'removed_worker'
            """, Integer.class);
        assertEquals(1, assignmentReferences);
    }

    @Test
    void duplicateKeyRotationIsRejected() {
        workerRepository.create(new Worker("rotation_a", new byte[32], NOW.plusSeconds(3600), null, NOW, NOW, null));
        byte[] secondHash = new byte[32];
        secondHash[0] = 5;
        workerRepository.create(new Worker("rotation_b", secondHash, NOW.plusSeconds(3600), null, NOW, NOW, null));

        assertThrows(
            DuplicateKeyException.class,
            () -> workerRepository.replaceActiveKey("rotation_a", secondHash, NOW.plusSeconds(7200))
        );
    }

    @Test
    void operationsAgainstRemovedOrMissingWorkersReturnFalse() {
        workerRepository
            .create(new Worker("removed_operation_worker", new byte[32], NOW.plusSeconds(3600), null, NOW, NOW, null));
        assertTrue(workerRepository.remove("removed_operation_worker", NOW.plusSeconds(40)));

        assertFalse(workerRepository.updateLastSeenAt("removed_operation_worker", NOW.plusSeconds(50)));
        assertFalse(workerRepository.replaceActiveKey("removed_operation_worker", new byte[32], NOW.plusSeconds(7200)));
        assertFalse(workerRepository.remove("removed_operation_worker", NOW.plusSeconds(60)));
        assertFalse(workerRepository.updateLastSeenAt("missing_worker", NOW.plusSeconds(50)));
        assertFalse(workerRepository.replaceActiveKey("missing_worker", new byte[32], NOW.plusSeconds(7200)));
        assertFalse(workerRepository.remove("missing_worker", NOW.plusSeconds(60)));
    }

    private void cleanupAssignmentData(
        String requestId,
        String workerId,
        String jobName) {
        jdbcTemplate.update(
            "DELETE FROM assignments WHERE request_id = ?",
            requestId
        );
        jdbcTemplate.update(
            "DELETE FROM requests WHERE request_id = ?",
            requestId
        );
        jdbcTemplate.update(
            "DELETE FROM workers WHERE worker_id = ?",
            workerId
        );
        jdbcTemplate.update(
            "DELETE FROM jobs WHERE job_name = ?",
            jobName
        );
    }

    private void insertJob(String jobName) {
        jdbcTemplate.update("INSERT INTO jobs (job_name, description) VALUES (?, NULL)", jobName);
    }

    private Request request(
        String requestId,
        String jobName,
        String status,
        Instant createdAt) {
        return new Request(
            requestId,
            jobName,
            JSON_MAPPER.readTree("{\"record_count\":10}"),
            JSON_MAPPER.readTree("{\"jobName\":\"" + jobName + "\"}"),
            status,
            null,
            createdAt,
            null,
            null,
            null,
            1
        );
    }

    private void insertJobRequirement(String jobName, String requirementName, String requirementType,
        boolean mandatory) {
        jdbcTemplate.update("""
            INSERT INTO job_requirements (
                job_name,
                requirement_name,
                requirement_type,
                mandatory
            )
            VALUES (?, ?, ?, ?)
            """, jobName, requirementName, requirementType, mandatory);
    }

    private void insertWorker(String workerId) {
        insertWorker(workerId, new byte[32]);
    }

    private void insertWorker(String workerId, byte[] keyHash) {
        byte[] hash = Arrays.copyOf(keyHash, keyHash.length);
        jdbcTemplate.update("""
            INSERT INTO workers (
                worker_id,
                active_key_hash,
                active_key_expiry,
                created_at,
                last_seen_at
            )
            VALUES (?, ?, ?, ?, ?)
            """, workerId, hash, Timestamp.from(NOW.plusSeconds(3600)), Timestamp.from(NOW), Timestamp.from(NOW));
    }

    private void insertRequest(String requestId, String jobName) {
        jdbcTemplate.update("""
            INSERT INTO requests (
                request_id,
                job_name,
                requirements,
                original_request,
                status,
                created_at
            )
            VALUES (?, ?, '{}'::jsonb, '{}'::jsonb, 'QUEUED', ?)
            """, requestId, jobName, Timestamp.from(NOW));
    }

    private void insertAssignment(String requestId, String assignmentId, int assignmentNumber, String workerId) {
        jdbcTemplate.update("""
            INSERT INTO assignments (
                request_id,
                assignment_id,
                assignment_number,
                worker_id,
                status,
                assigned_at
            )
            VALUES (?, ?, ?, ?, 'RUNNING', ?)
            """, requestId, assignmentId, assignmentNumber, workerId, Timestamp.from(NOW));
    }

    @Test
    void requestQueueRestorationCombinesPersistedRequestsAndOutstandingAssignments() {
        String jobName = "queue_restoration";
        String workerId = "queue_restoration_worker";

        String queuedFirst = "queue_restoration_queued_first";
        String queuedLater = "queue_restoration_queued_later";
        String runningOutstanding = "queue_restoration_running_outstanding";
        String runningWithoutAssignment = "queue_restoration_running_without_assignment";
        String terminal = "queue_restoration_terminal";

        try {
            jobRepository.create(new Job(jobName, null));
            insertWorker(workerId);

            requestRepository.create(
                request(
                    queuedLater,
                    jobName,
                    "QUEUED",
                    NOW.plusSeconds(20)
                )
            );
            requestRepository.create(
                request(
                    queuedFirst,
                    jobName,
                    "QUEUED",
                    NOW
                )
            );
            requestRepository.create(
                request(
                    runningOutstanding,
                    jobName,
                    "RUNNING",
                    NOW.plusSeconds(30)
                )
            );
            requestRepository.create(
                request(
                    runningWithoutAssignment,
                    jobName,
                    "RUNNING",
                    NOW.plusSeconds(40)
                )
            );
            requestRepository.create(
                request(
                    terminal,
                    jobName,
                    "SUCCEEDED",
                    NOW.plusSeconds(50)
                )
            );

            assignmentRepository.create(
                runningOutstanding,
                workerId,
                NOW.plusSeconds(35)
            );

            requestQueueRestorer.restore();

            assertEquals(
                List.of(queuedFirst, queuedLater, runningOutstanding),
                requestQueue.findByJobNames(List.of(jobName))
                    .stream()
                    .map(request -> request.requestId())
                    .toList()
            );
        } finally {
            requestQueue.removeById(queuedFirst);
            requestQueue.removeById(queuedLater);
            requestQueue.removeById(runningOutstanding);
        }
    }
}
