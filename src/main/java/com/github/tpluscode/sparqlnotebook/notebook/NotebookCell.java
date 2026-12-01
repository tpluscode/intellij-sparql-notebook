package com.github.tpluscode.sparqlnotebook.notebook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Iterator;
import java.util.Map;
import java.util.Objects;

public final class NotebookCell {
    public static final int MARKDOWN = 1;
    public static final int CODE = 2;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final int kind;
    private final String language;
    private String value;
    private final ObjectNode metadata;
    private final boolean metadataPresent;
    private final ObjectNode additionalFields;

    NotebookCell(
            int kind,
            String language,
            String value,
            ObjectNode metadata,
            boolean metadataPresent,
            ObjectNode additionalFields
    ) {
        this.kind = kind;
        this.language = Objects.requireNonNull(language);
        this.value = Objects.requireNonNull(value);
        this.metadata = metadata.deepCopy();
        this.metadataPresent = metadataPresent;
        this.additionalFields = additionalFields.deepCopy();
    }

    public static NotebookCell markdown(String value) {
        return new NotebookCell(MARKDOWN, "markdown", value, OBJECT_MAPPER.createObjectNode(), true,
                OBJECT_MAPPER.createObjectNode());
    }

    public static NotebookCell sparql(String value) {
        return new NotebookCell(CODE, "sparql", value, OBJECT_MAPPER.createObjectNode(), true,
                OBJECT_MAPPER.createObjectNode());
    }

    public int kind() {
        return kind;
    }

    public String language() {
        return language;
    }

    public String value() {
        return value;
    }

    public void setValue(String value) {
        this.value = Objects.requireNonNull(value);
    }

    public String linkedFile() {
        JsonNode file = metadata.get("file");
        return file != null && file.isTextual() ? file.asText() : null;
    }

    public void setLinkedFile(String file) {
        if (file == null) {
            metadata.remove("file");
        } else {
            metadata.put("file", file);
        }
    }

    JsonNode toJson() {
        ObjectNode result = additionalFields.deepCopy();
        result.put("kind", kind);
        result.put("language", language);
        result.put("value", value);
        if (metadataPresent || !metadata.isEmpty()) {
            result.set("metadata", metadata.deepCopy());
        }
        return result;
    }

    static NotebookCell fromJson(ObjectNode node) {
        int kind = node.path("kind").intValue();
        String language = node.path("language").textValue();
        String value = node.path("value").textValue();
        JsonNode metadataNode = node.get("metadata");
        ObjectNode metadata = metadataNode instanceof ObjectNode objectNode
                ? objectNode
                : OBJECT_MAPPER.createObjectNode();
        ObjectNode additionalFields = OBJECT_MAPPER.createObjectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            if (!field.getKey().equals("kind") && !field.getKey().equals("language")
                    && !field.getKey().equals("value") && !field.getKey().equals("metadata")) {
                additionalFields.set(field.getKey(), field.getValue().deepCopy());
            }
        }
        return new NotebookCell(kind, language, value, metadata, metadataNode != null, additionalFields);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof NotebookCell cell)) {
            return false;
        }
        return kind == cell.kind
                && metadataPresent == cell.metadataPresent
                && language.equals(cell.language)
                && value.equals(cell.value)
                && metadata.equals(cell.metadata)
                && additionalFields.equals(cell.additionalFields);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, language, value, metadata, metadataPresent, additionalFields);
    }
}