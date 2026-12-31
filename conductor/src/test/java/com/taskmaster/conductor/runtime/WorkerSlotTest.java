package com.taskmaster.conductor.runtime;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkerSlotTest {
    @ParameterizedTest
    @EnumSource(WorkerSlotStatus.class)
    void validStatusesAreAccepted(WorkerSlotStatus status) {
        if (status == WorkerSlotStatus.WAITING) {
            WorkerSlot slot = new WorkerSlot(
                status,
                Map.of(),
                null,
                null
            );
            assertEquals(status, slot.status());
        } else {
            WorkerSlot slot = new WorkerSlot(
                status,
                Map.of(),
                "request-a",
                "request-a_1"
            );
            assertEquals(status, slot.status());
        }
    }

    @Test
    void waitingSlotWithEmptyMetricsIsValid() {
        WorkerSlot slot = new WorkerSlot(
            WorkerSlotStatus.WAITING,
            Map.of(),
            null,
            null
        );

        assertEquals(Map.of(), slot.metrics());
        assertNull(slot.requestId());
        assertNull(slot.assignmentId());
    }

    @Test
    void workingSlotWithMetricsAndIdsIsValid() {
        WorkerSlot slot = new WorkerSlot(
            WorkerSlotStatus.WORKING,
            Map.of("cpu", "50"),
            "request-a",
            "request-a_1"
        );

        assertEquals(Map.of("cpu", "50"), slot.metrics());
        assertEquals("request-a", slot.requestId());
        assertEquals("request-a_1", slot.assignmentId());
    }

    @Test
    void cancellingSlotWithMetricsAndIdsIsValid() {
        WorkerSlot slot = new WorkerSlot(
            WorkerSlotStatus.CANCELLING,
            Map.of("cpu", "50"),
            "request-a",
            "request-a_1"
        );

        assertEquals("request-a", slot.requestId());
        assertEquals("request-a_1", slot.assignmentId());
    }

    @Test
    void nullStatusIsRejected() {
        assertThrows(NullPointerException.class, () ->
            new WorkerSlot(null, Map.of(), null, null)
        );
    }

    @Test
    void nullMetricsIsRejected() {
        assertThrows(NullPointerException.class, () ->
            new WorkerSlot(
                WorkerSlotStatus.WAITING,
                null,
                null,
                null
            )
        );
    }

    @ParameterizedTest
    @CsvSource({
        "WORKING,request",
        "WORKING,assignment",
        "CANCELLING,request",
        "CANCELLING,assignment"
    })
    void occupiedSlotRejectsBlankIds(
        WorkerSlotStatus status,
        String blankField
    ) {
        String requestId = blankField.equals("request") ? " " : "request-a";
        String assignmentId =
            blankField.equals("assignment") ? "\t" : "request-a_1";

        assertThrows(IllegalArgumentException.class, () ->
            new WorkerSlot(status, Map.of(), requestId, assignmentId)
        );
    }

    @Test
    void waitingSlotRejectsRequestId() {
        assertThrows(IllegalArgumentException.class, () ->
            new WorkerSlot(
                WorkerSlotStatus.WAITING,
                Map.of(),
                "request-a",
                null
            )
        );
    }

    @Test
    void waitingSlotRejectsAssignmentId() {
        assertThrows(IllegalArgumentException.class, () ->
            new WorkerSlot(
                WorkerSlotStatus.WAITING,
                Map.of(),
                null,
                "request-a_1"
            )
        );
    }

    @ParameterizedTest
    @CsvSource({
        "WORKING,request",
        "WORKING,assignment",
        "CANCELLING,request",
        "CANCELLING,assignment"
    })
    void occupiedSlotRejectsMissingIds(
        WorkerSlotStatus status,
        String missingField
    ) {
        String requestId =
            missingField.equals("request") ? null : "request-a";
        String assignmentId =
            missingField.equals("assignment") ? null : "request-a_1";

        assertThrows(IllegalArgumentException.class, () ->
            new WorkerSlot(status, Map.of(), requestId, assignmentId)
        );
    }

    @Test
    void constructionDefensivelyCopiesMetrics() {
        Map<String, String> original = new HashMap<>();
        original.put("cpu", "50");
        WorkerSlot slot = new WorkerSlot(
            WorkerSlotStatus.WORKING,
            original,
            "request-a",
            "request-a_1"
        );

        original.put("cpu", "90");

        assertEquals(Map.of("cpu", "50"), slot.metrics());
    }

    @Test
    void accessorReturnsDefensiveMetricsCopy() {
        WorkerSlot slot = new WorkerSlot(
            WorkerSlotStatus.WORKING,
            Map.of("cpu", "50"),
            "request-a",
            "request-a_1"
        );

        Map<String, String> returned = slot.metrics();
        returned.put("cpu", "90");

        assertNotSame(slot.metrics(), returned);
        assertEquals(Map.of("cpu", "50"), slot.metrics());
    }

    @Test
    void equalityAndHashCodeUseMetricsContent() {
        WorkerSlot first = new WorkerSlot(
            WorkerSlotStatus.WORKING,
            Map.of("cpu", "50", "memory", "20"),
            "request-a",
            "request-a_1"
        );
        WorkerSlot equivalent = new WorkerSlot(
            WorkerSlotStatus.WORKING,
            Map.of("memory", "20", "cpu", "50"),
            "request-a",
            "request-a_1"
        );
        WorkerSlot different = new WorkerSlot(
            WorkerSlotStatus.WORKING,
            Map.of("cpu", "90", "memory", "20"),
            "request-a",
            "request-a_1"
        );

        assertEquals(first, equivalent);
        assertEquals(first.hashCode(), equivalent.hashCode());
        assertFalse(first.equals(different));
        assertNotEquals(first.hashCode(), different.hashCode());
    }
}
