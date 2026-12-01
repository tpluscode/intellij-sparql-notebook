package com.github.tpluscode.sparqlnotebook.notebook;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

public final class NotebookSerializer {
    private final ObjectMapper objectMapper;

    public NotebookSerializer() {
        this(new ObjectMapper()
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION));
    }

    NotebookSerializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Notebook deserialize(String json) {
        if (json == null) {
            throw new NotebookFormatException("Notebook JSON must not be null");
        }
        final JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new NotebookFormatException("Notebook contains invalid JSON", e);
        }
        if (root == null || !root.isArray()) {
            throw new NotebookFormatException("Notebook must be a JSON array of cells");
        }

        var cells = new java.util.ArrayList<NotebookCell>();
        for (int index = 0; index < root.size(); index++) {
            JsonNode cellNode = root.get(index);
            if (!(cellNode instanceof ObjectNode objectNode)) {
                throw new NotebookFormatException("Cell " + index + " must be a JSON object");
            }
            JsonNode kind = objectNode.get("kind");
            if (kind == null || !kind.isIntegralNumber() || !kind.canConvertToInt()
                    || kind.intValue() != NotebookCell.MARKDOWN && kind.intValue() != NotebookCell.CODE) {
                throw new NotebookFormatException("Cell " + index + " has an unsupported kind");
            }
            if (!objectNode.path("language").isTextual()) {
                throw new NotebookFormatException("Cell " + index + " must have a string language");
            }
            if (!objectNode.path("value").isTextual()) {
                throw new NotebookFormatException("Cell " + index + " must have a string value");
            }
            JsonNode metadata = objectNode.get("metadata");
            if (metadata != null && !metadata.isObject()) {
                throw new NotebookFormatException("Cell " + index + " metadata must be a JSON object");
            }
            JsonNode linkedFile = metadata == null ? null : metadata.get("file");
            if (linkedFile != null && !linkedFile.isTextual()) {
                throw new NotebookFormatException("Cell " + index + " linked file must be a string");
            }
            cells.add(NotebookCell.fromJson(objectNode));
        }
        return Notebook.of(cells);
    }

    public String serialize(Notebook notebook) {
        ArrayNode root = objectMapper.createArrayNode();
        for (NotebookCell cell : notebook.cells()) {
            root.add(cell.toJson());
        }
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new NotebookFormatException("Unable to serialize notebook", e);
        }
    }
}