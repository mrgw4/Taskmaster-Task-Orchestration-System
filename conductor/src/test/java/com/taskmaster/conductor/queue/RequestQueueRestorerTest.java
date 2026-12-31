package com.taskmaster.conductor.queue;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import com.taskmaster.conductor.persistence.Request;
import com.taskmaster.conductor.persistence.RequestRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RequestQueueRestorerTest {
    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final RequestRepository requestRepository =
        mock(RequestRepository.class);
    private final InMemoryRequestQueue requestQueue =
        new InMemoryRequestQueue();
    private final RequestQueueRestorer restorer =
        new RequestQueueRestorer(requestRepository, requestQueue);

    @Test
    void restoreAddsQueuedAndRequeuesRunningOutstandingAtBack() {
        Request queuedOne = request("queued-one", "QUEUED", null);
        Request runningOutstanding =
            request("running-outstanding", "RUNNING", "running-outstanding_1");
        Request runningNoOutstanding =
            request("running-no-outstanding", "RUNNING", null);
        Request queuedTwo = request("queued-two", "QUEUED", null);

        when(requestRepository.findActiveInCreationOrder()).thenReturn(List.of(
            queuedOne,
            runningOutstanding,
            runningNoOutstanding,
            queuedTwo
        ));
        when(
            requestRepository
                .findRunningWithOutstandingAssignmentInCreationOrder()
        ).thenReturn(List.of(runningOutstanding));

        restorer.restore();

        assertEquals(
            List.of(
                queuedOne,
                queuedTwo,
                runningOutstanding
            ),
            requestQueue.findByJobNames(Set.of("job-a"))
        );
    }

    @Test
    void restoreRejectsNonEmptyQueueWithoutModifyingContents() {
        Request existing = request("existing", "QUEUED", null);
        requestQueue.add(existing);

        IllegalStateException exception = assertThrows(
            IllegalStateException.class,
            restorer::restore
        );

        assertEquals(
            "Request queue restoration requires an empty queue",
            exception.getMessage()
        );
        assertEquals(
            List.of(existing),
            requestQueue.findByJobNames(Set.of("job-a"))
        );
    }

    @Test
    void restoreDoesNotAddRunningRequestsWithTerminalAssignmentsOrNoAssignment() {
        Request queued = request("queued", "QUEUED", null);
        Request runningTerminal =
            request("running-terminal", "RUNNING", "running-terminal_1");
        Request runningNoAssignment =
            request("running-no-assignment", "RUNNING", null);
        Request succeeded =
            request("succeeded", "SUCCEEDED", "succeeded_1");
        Request failed =
            request("failed", "FAILED", "failed_1");

        when(requestRepository.findActiveInCreationOrder()).thenReturn(List.of(
            queued,
            runningTerminal,
            runningNoAssignment,
            succeeded,
            failed
        ));
        when(
            requestRepository
                .findRunningWithOutstandingAssignmentInCreationOrder()
        ).thenReturn(List.of());

        restorer.restore();

        assertEquals(
            List.of(queued),
            requestQueue.findByJobNames(Set.of("job-a"))
        );
    }

    @Test
    void restorePreservesOutstandingRequestRelativeCreationOrder() {
        Request queued = request("queued", "QUEUED", null);
        Request outstandingOne =
            request("outstanding-one", "RUNNING", "outstanding-one_1");
        Request outstandingTwo =
            request("outstanding-two", "RUNNING", "outstanding-two_1");

        when(requestRepository.findActiveInCreationOrder()).thenReturn(List.of(
            queued,
            outstandingOne,
            outstandingTwo
        ));
        when(
            requestRepository
                .findRunningWithOutstandingAssignmentInCreationOrder()
        ).thenReturn(List.of(outstandingOne, outstandingTwo));

        restorer.restore();

        assertEquals(
            List.of(queued, outstandingOne, outstandingTwo),
            requestQueue.findByJobNames(Set.of("job-a"))
        );
    }

    private Request request(
        String requestId,
        String status,
        String authoritativeAssignmentId
    ) {
        return new Request(
            requestId,
            "job-a",
            JSON_MAPPER.readTree("{}"),
            JSON_MAPPER.readTree("{}"),
            status,
            null,
            NOW,
            null,
            null,
            authoritativeAssignmentId,
            1
        );
    }
}
