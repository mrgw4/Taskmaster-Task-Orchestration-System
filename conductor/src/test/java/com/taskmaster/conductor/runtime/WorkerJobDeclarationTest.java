package com.taskmaster.conductor.runtime;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkerJobDeclarationTest {
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    @Test
    void acceptsEmptyRequirementsObject() {
        WorkerJobDeclaration declaration = new WorkerJobDeclaration(
            "resize_image",
            JSON_MAPPER.readTree("{}")
        );

        assertEquals("resize_image", declaration.jobName());
        assertEquals(JSON_MAPPER.readTree("{}"), declaration.requirements());
    }

    @Test
    void rejectsBlankJobName() {
        assertThrows(IllegalArgumentException.class, () ->
            new WorkerJobDeclaration(
                " ",
                JSON_MAPPER.readTree("{}")
            )
        );
    }

    @Test
    void rejectsNullJobName() {
        assertThrows(NullPointerException.class, () ->
            new WorkerJobDeclaration(null, JSON_MAPPER.readTree("{}"))
        );
    }

    @Test
    void rejectsNullRequirements() {
        assertThrows(NullPointerException.class, () ->
            new WorkerJobDeclaration("resize_image", null)
        );
    }

    @Test
    void rejectsNonObjectRequirements() {
        assertThrows(IllegalArgumentException.class, () ->
            new WorkerJobDeclaration(
                "resize_image",
                JSON_MAPPER.readTree("[]")
            )
        );
    }

    @Test
    void requirementsAreDefensivelyCopied() {
        ObjectNode original = (ObjectNode)
            JSON_MAPPER.readTree("{\"format\":\"PNG\"}");
        WorkerJobDeclaration declaration =
            new WorkerJobDeclaration("resize_image", original);

        original.put("format", "JPEG");
        assertEquals(
            JSON_MAPPER.readTree("{\"format\":\"PNG\"}"),
            declaration.requirements()
        );

        ObjectNode returned = (ObjectNode) declaration.requirements();
        returned.put("format", "JPEG");
        assertEquals(
            JSON_MAPPER.readTree("{\"format\":\"PNG\"}"),
            declaration.requirements()
        );
    }

    @Test
    void equalityAndHashCodeUseRequirementsContent() {
        WorkerJobDeclaration first = new WorkerJobDeclaration(
            "resize_image",
            JSON_MAPPER.readTree("{\"format\":\"PNG\"}")
        );
        WorkerJobDeclaration equivalent = new WorkerJobDeclaration(
            "resize_image",
            JSON_MAPPER.readTree("{\"format\":\"PNG\"}")
        );
        WorkerJobDeclaration different = new WorkerJobDeclaration(
            "resize_image",
            JSON_MAPPER.readTree("{\"format\":\"JPEG\"}")
        );

        assertEquals(first, equivalent);
        assertEquals(first.hashCode(), equivalent.hashCode());
        assertFalse(first.equals(different));
    }
}
