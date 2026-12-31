package com.taskmaster.conductor.queue;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import com.taskmaster.conductor.persistence.Request;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryRequestQueueTest {
    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final InMemoryRequestQueue queue = new InMemoryRequestQueue();

    @Test
    void addAndRemoveById() {
        Request request = request("request-a", "job-a");

        assertTrue(queue.add(request));
        assertEquals(1, queue.size());
        assertTrue(queue.removeById("request-a"));
        assertEquals(0, queue.size());
    }

    @Test
    void duplicateAddReturnsFalseWithoutModifyingQueue() {
        Request first = request("request-a", "job-a");
        Request replacement = request("request-a", "job-b");

        assertTrue(queue.add(first));
        assertFalse(queue.add(replacement));
        assertEquals(
            List.of(first),
            queue.findByJobNames(Set.of("job-a", "job-b"))
        );
    }

    @Test
    void filteringPreservesOrderAndDoesNotModifyQueue() {
        Request first = request("request-a", "job-a");
        Request second = request("request-b", "job-b");
        Request third = request("request-c", "job-a");
        queue.add(first);
        queue.add(second);
        queue.add(third);

        assertEquals(
            List.of(first, third),
            queue.findByJobNames(Set.of("job-a"))
        );
        assertEquals(
            List.of(first, second, third),
            queue.findByJobNames(Set.of("job-a", "job-b"))
        );
    }

    @Test
    void requeueMovesExistingRequestToBack() {
        Request first = request("request-a", "job-a");
        Request second = request("request-b", "job-b");
        Request replacement = request("request-a", "job-c");
        queue.add(first);
        queue.add(second);

        queue.requeue(replacement);

        assertEquals(
            List.of(second, replacement),
            queue.findByJobNames(Set.of("job-a", "job-b", "job-c"))
        );
    }

    @Test
    void missingRemoveReturnsFalse() {
        assertFalse(queue.removeById("missing-request"));
    }

    @Test
    void emptyJobNamesReturnsEmptyList() {
        queue.add(request("request-a", "job-a"));

        assertEquals(List.of(), queue.findByJobNames(Set.of()));
        assertEquals(1, queue.size());
    }

    private Request request(String requestId, String jobName) {
        return new Request(
            requestId,
            jobName,
            JSON_MAPPER.readTree("{}"),
            JSON_MAPPER.readTree("{}"),
            "QUEUED",
            null,
            NOW,
            null,
            null,
            null,
            1
        );
    }
}
