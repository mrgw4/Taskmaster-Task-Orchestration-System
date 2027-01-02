package com.taskmaster.conductor.runtime;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkerRuntimeTest {
    private static final Instant NOW = Instant.parse("2026-12-31T00:00:00Z");
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    @Test
    void validAwaitingInitialHeartbeatState() {
        WorkerRuntime runtime = new WorkerRuntime(
            "worker-a",
            List.of(declaration("resize_image", "{}")),
            2,
            List.of(),
            null,
            1,
            WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
        );

        assertEquals("worker-a", runtime.workerId());
        assertEquals(2, runtime.capacity());
        assertEquals(List.of(), runtime.slots());
        assertNull(runtime.lastHeartbeatAt());
        assertEquals(
            WorkerAvailability.AWAITING_INITIAL_HEARTBEAT,
            runtime.availability()
        );
    }

    @Test
    void validReconcilingState() {
        WorkerRuntime runtime = new WorkerRuntime(
            "worker-a",
            List.of(declaration("resize_image", "{}")),
            2,
            List.of(),
            NOW,
            1,
            WorkerAvailability.RECONCILING
        );

        assertEquals(NOW, runtime.lastHeartbeatAt());
        assertEquals(WorkerAvailability.RECONCILING, runtime.availability());
    }

    @Test
    void validAvailableState() {
        WorkerRuntime runtime = new WorkerRuntime(
            "worker-a",
            List.of(declaration("resize_image", "{}")),
            2,
            List.of(
                waitingSlot(),
                waitingSlot()
            ),
            NOW,
            1,
            WorkerAvailability.AVAILABLE
        );

        assertEquals(2, runtime.slots().size());
        assertEquals(WorkerAvailability.AVAILABLE, runtime.availability());
    }

    @Test
    void rejectsNullWorkerId() {
        assertThrows(
            NullPointerException.class,
            () -> new WorkerRuntime(
                null,
                List.of(declaration("resize_image", "{}")),
                1,
                List.of(),
                null,
                1,
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
            )
        );
    }

    @Test
    void rejectsBlankWorkerId() {
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                " ",
                List.of(declaration("resize_image", "{}")),
                1,
                List.of(),
                null,
                1,
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
            )
        );
    }

    @Test
    void rejectsNullOrEmptyDeclarations() {
        assertThrows(
            NullPointerException.class,
            () -> new WorkerRuntime(
                "worker-a",
                null,
                1,
                List.of(),
                null,
                1,
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
            )
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(),
                1,
                List.of(),
                null,
                1,
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
            )
        );
    }

    @Test
    void rejectsZeroOrNegativeCapacity() {
        assertThrows(
            IllegalArgumentException.class,
            () -> runtimeWithCapacity(0)
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> runtimeWithCapacity(-1)
        );
    }

    @Test
    void rejectsNullSlots() {
        assertThrows(
            NullPointerException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                1,
                null,
                null,
                1,
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
            )
        );
    }

    @Test
    void rejectsNullAvailability() {
        assertThrows(
            NullPointerException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                1,
                List.of(),
                null,
                1,
                null
            )
        );
    }

    @Test
    void rejectsNonPositiveConnectionGeneration() {
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                1,
                List.of(),
                null,
                0,
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
            )
        );
    }

    @Test
    void awaitingInitialHeartbeatRejectsHeartbeatOrSlots() {
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                1,
                List.of(),
                NOW,
                1,
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
            )
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                1,
                List.of(waitingSlot()),
                null,
                1,
                WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
            )
        );
    }

    @Test
    void reconcilingAndAvailableRequireHeartbeatTimestamp() {
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                1,
                List.of(),
                null,
                1,
                WorkerAvailability.RECONCILING
            )
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                1,
                List.of(),
                null,
                1,
                WorkerAvailability.AVAILABLE
            )
        );
    }

    @Test
    void availableRequiresSlotCollectionMatchingCapacity() {
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                2,
                List.of(waitingSlot()),
                NOW,
                1,
                WorkerAvailability.AVAILABLE
            )
        );
    }

    @Test
    void reconcilingSlotsMustBeEmptyOrMatchCapacity() {
        assertThrows(
            IllegalArgumentException.class,
            () -> new WorkerRuntime(
                "worker-a",
                List.of(declaration("resize_image", "{}")),
                2,
                List.of(waitingSlot()),
                NOW,
                1,
                WorkerAvailability.RECONCILING
            )
        );
    }

    @Test
    void reconcilingMayRetainCompleteApprovedSlotCollection() {
        WorkerRuntime runtime = new WorkerRuntime(
            "worker-a",
            List.of(declaration("resize_image", "{}")),
            2,
            List.of(waitingSlot(), waitingSlot()),
            NOW,
            1,
            WorkerAvailability.RECONCILING
        );

        assertEquals(2, runtime.slots().size());
        assertEquals(WorkerAvailability.RECONCILING, runtime.availability());
    }

    @Test
    void exactDuplicateDeclarationsAreDeduplicated() {
        WorkerJobDeclaration declaration = declaration("resize_image", "{\"format\":\"PNG\"}");
        WorkerRuntime runtime = new WorkerRuntime(
            "worker-a",
            List.of(declaration, declaration),
            1,
            List.of(),
            null,
            1,
            WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
        );

        assertEquals(1, runtime.declarations().size());
    }

    @Test
    void differentDeclarationsForSameJobRemainSeparate() {
        WorkerRuntime runtime = new WorkerRuntime(
            "worker-a",
            List.of(
                declaration("resize_image", "{\"format\":\"PNG\"}"),
                declaration("resize_image", "{\"format\":\"JPEG\"}")
            ),
            1,
            List.of(),
            null,
            1,
            WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
        );

        assertEquals(2, runtime.declarations().size());
    }

    @Test
    void declarationsAndSlotsCollectionsAreDefensivelyCopied() {
        List<WorkerJobDeclaration> declarations = new ArrayList<>(List.of(declaration("resize_image", "{}")));
        List<WorkerSlot> slots = new ArrayList<>(List.of(waitingSlot()));
        WorkerRuntime runtime = new WorkerRuntime(
            "worker-a",
            declarations,
            1,
            slots,
            NOW,
            1,
            WorkerAvailability.AVAILABLE
        );

        declarations.clear();
        slots.clear();

        assertEquals(1, runtime.declarations().size());
        assertEquals(1, runtime.slots().size());
        assertThrows(
            UnsupportedOperationException.class,
            () -> runtime.declarations().clear()
        );
        assertThrows(
            UnsupportedOperationException.class,
            () -> runtime.slots().clear()
        );
    }

    @Test
    void equalityAndHashCodeUseCollectionContents() {
        WorkerRuntime first = availableRuntime();
        WorkerRuntime equivalent = availableRuntime();
        WorkerRuntime different = new WorkerRuntime(
            "worker-a",
            List.of(declaration("resize_image", "{\"format\":\"JPEG\"}")),
            2,
            List.of(waitingSlot(), waitingSlot()),
            NOW,
            1,
            WorkerAvailability.AVAILABLE
        );

        assertEquals(first, equivalent);
        assertEquals(first.hashCode(), equivalent.hashCode());
        assertFalse(first.equals(different));
    }

    private WorkerRuntime availableRuntime() {
        return new WorkerRuntime(
            "worker-a",
            List.of(declaration("resize_image", "{\"format\":\"PNG\"}")),
            2,
            List.of(waitingSlot(), waitingSlot()),
            NOW,
            1,
            WorkerAvailability.AVAILABLE
        );
    }

    private WorkerJobDeclaration declaration(
        String jobName,
        String requirements) {
        return new WorkerJobDeclaration(
            jobName,
            JSON_MAPPER.readTree(requirements)
        );
    }

    private WorkerSlot waitingSlot() {
        return new WorkerSlot(
            WorkerSlotStatus.WAITING,
            Map.of(),
            null,
            null
        );
    }

    private WorkerRuntime runtimeWithCapacity(int capacity) {
        return new WorkerRuntime(
            "worker-a",
            List.of(declaration("resize_image", "{}")),
            capacity,
            List.of(),
            null,
            1,
            WorkerAvailability.AWAITING_INITIAL_HEARTBEAT
        );
    }
}
