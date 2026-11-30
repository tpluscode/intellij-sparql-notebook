package com.github.tpluscode.sparqlnotebook.notebook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpstreamFormatCharacterizationTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void fixtureDocumentsCellShapeAndForwardCompatibleData() throws IOException {
        try (InputStream fixture = getClass().getResourceAsStream("/upstream/characterization.sparqlbook")) {
            assertNotNull(fixture);
            JsonNode notebook = objectMapper.readTree(fixture);

            assertTrue(notebook.isArray());
            assertEquals(2, notebook.size());
            assertEquals(1, notebook.get(0).path("kind").asInt());
            assertEquals("markdown", notebook.get(0).path("language").asText());
            assertEquals(2, notebook.get(1).path("kind").asInt());
            assertEquals("sparql", notebook.get(1).path("language").asText());
            assertEquals("queries/example.rq", notebook.get(1).path("metadata").path("file").asText());
            assertTrue(notebook.get(1).path("metadata").path("custom").path("keep").asBoolean());
            assertTrue(notebook.get(1).path("futureCellField").path("keep").asBoolean());
        }
    }
}