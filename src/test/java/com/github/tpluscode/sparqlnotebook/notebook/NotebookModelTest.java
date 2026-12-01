package com.github.tpluscode.sparqlnotebook.notebook;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotebookModelTest {
    @TempDir
    Path temporaryDirectory;

    private final NotebookSerializer serializer = new NotebookSerializer();

    @Test
    void roundTripPreservesUnknownCellAndMetadataFields() {
        String input = """
                [{"kind":2,"language":"sparql","value":"ASK {}","metadata":{"custom":{"keep":true}},"future":{"keep":true}}]
                """;

        String output = serializer.serialize(serializer.deserialize(input));

        assertEquals(serializer.deserialize(input), serializer.deserialize(output));
        assertTrue(output.contains("\"future\""));
        assertTrue(output.contains("\"custom\""));
    }

    @Test
    void rejectsMalformedJsonAndInvalidNotebookStructures() {
        assertThrows(NotebookFormatException.class, () -> serializer.deserialize("{"));
        assertThrows(NotebookFormatException.class, () -> serializer.deserialize("{}"));
        assertThrows(NotebookFormatException.class, () -> serializer.deserialize("[null]"));
        assertThrows(NotebookFormatException.class, () -> serializer.deserialize("[{\"kind\":2}]"));
        assertThrows(NotebookFormatException.class, () -> serializer.deserialize("[] {}"));
        assertThrows(NotebookFormatException.class,
                () -> serializer.deserialize("[{\"kind\":1,\"kind\":2,\"language\":\"sparql\",\"value\":\"\"}]"));
    }

    @Test
    void supportsAddingRemovingAndReorderingCells() {
        Notebook notebook = Notebook.empty();
        notebook.addCell(NotebookCell.markdown("first"));
        notebook.addCell(NotebookCell.sparql("SELECT * WHERE {}"));
        notebook.addCell(NotebookCell.markdown("last"));

        notebook.moveCell(2, 0);
        notebook.removeCell(1);

        assertEquals(2, notebook.cells().size());
        assertEquals("last", notebook.cells().get(0).value());
        assertEquals("SELECT * WHERE {}", notebook.cells().get(1).value());
    }

    @Test
    void invalidReorderDoesNotRemoveACell() {
        Notebook notebook = Notebook.empty();
        notebook.addCell(NotebookCell.markdown("first"));
        notebook.addCell(NotebookCell.markdown("second"));

        assertThrows(IndexOutOfBoundsException.class, () -> notebook.moveCell(0, 2));

        assertEquals(2, notebook.cells().size());
        assertEquals("first", notebook.cells().get(0).value());
    }

    @Test
    void loadsAndSavesLinkedQueryFilesRelativeToNotebook() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("queries/query.rq");
        Files.createDirectories(queryFile.getParent());
        Files.writeString(queryFile, "SELECT * WHERE { ?s ?p ?o }");
        Notebook notebook = linkedNotebook("queries/query.rq", "outdated notebook copy");
        LinkedQueryFiles linkedFiles = new LinkedQueryFiles();

        linkedFiles.load(notebook, notebookFile);
        notebook.cells().get(0).setValue("ASK { ?s ?p ?o }");
        linkedFiles.save(notebook, notebookFile);

        assertEquals("SELECT * WHERE { ?s ?p ?o }", Files.readString(queryFile));
        assertEquals(1, recoveryFiles().size());
        assertEquals("ASK { ?s ?p ?o }", Files.readString(recoveryFiles().get(0)));
    }

    @Test
    void attachesAnExistingQueryFileAndRejectsMissingFilesWithoutChangingCell() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Files.writeString(temporaryDirectory.resolve("query.sparql"), "ASK {}");
        NotebookCell cell = NotebookCell.sparql("original");
        LinkedQueryFiles links = new LinkedQueryFiles();

        assertThrows(LinkedFileConflictException.class, () -> links.attach(cell, notebookFile, "missing.rq"));
        assertEquals("original", cell.value());
        links.attach(cell, notebookFile, "query.sparql");
        assertEquals("ASK {}", cell.value());
        assertEquals("query.sparql", cell.linkedFile());
    }

    @Test
    void preservesNotebookEditsWhenLinkedFileChangesIsDeletedOrReplaced() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("query.rq");
        Files.writeString(queryFile, "SELECT * WHERE {}");
        Notebook notebook = linkedNotebook("query.rq", "SELECT * WHERE {}");
        LinkedQueryFiles linkedFiles = new LinkedQueryFiles();
        linkedFiles.load(notebook, notebookFile);
        notebook.cells().get(0).setValue("ASK {}");

        Files.writeString(queryFile, "external edit");
        assertDoesNotThrow(() -> linkedFiles.save(notebook, notebookFile));
        assertEquals("external edit", Files.readString(queryFile));
        assertEquals("ASK {}", Files.readString(recoveryFiles().get(0)));

        Files.delete(queryFile);
        notebook.cells().get(0).setValue("SELECT * WHERE { ?s ?p ?o }");
        assertDoesNotThrow(() -> linkedFiles.save(notebook, notebookFile));
        assertTrue(Files.notExists(queryFile));
        assertEquals(2, recoveryFiles().size());

        Files.writeString(queryFile, "replacement");
        notebook.cells().get(0).setValue("CONSTRUCT {} WHERE {}");
        assertDoesNotThrow(() -> linkedFiles.save(notebook, notebookFile));
        assertEquals("replacement", Files.readString(queryFile));
        assertEquals(3, recoveryFiles().size());
    }

    @Test
    void doesNotReplaceLinkedSymbolicLinks() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path target = temporaryDirectory.resolve("target.rq");
        Path link = temporaryDirectory.resolve("link.rq");
        Files.writeString(target, "ASK {}");
        Files.createSymbolicLink(link, target);
        Notebook notebook = linkedNotebook("link.rq", "");
        LinkedQueryFiles links = new LinkedQueryFiles();
        links.load(notebook, notebookFile);
        notebook.cells().get(0).setValue("SELECT * WHERE {}");

        assertDoesNotThrow(() -> links.save(notebook, notebookFile));
        assertTrue(Files.isSymbolicLink(link));
        assertEquals("ASK {}", Files.readString(target));
        assertEquals("SELECT * WHERE {}", Files.readString(recoveryFiles().get(0)));
    }

    @Test
    void loadingMissingLinkedFileDoesNotPartiallyReplaceNotebookCells() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path existingQueryFile = temporaryDirectory.resolve("existing.rq");
        Files.writeString(existingQueryFile, "SELECT * WHERE {}");
        Notebook notebook = Notebook.empty();
        notebook.addCell(linkedCell("existing.rq", "original first"));
        notebook.addCell(linkedCell("missing.rq", "original second"));

        assertThrows(LinkedFileConflictException.class,
                () -> new LinkedQueryFiles().load(notebook, notebookFile));

        assertEquals("original first", notebook.cells().get(0).value());
        assertEquals("original second", notebook.cells().get(1).value());
    }

    @Test
    void loadsEveryIdenticalLinkedCell() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Files.writeString(temporaryDirectory.resolve("same.rq"), "ASK {}");
        Notebook notebook = Notebook.empty();
        notebook.addCell(linkedCell("same.rq", "previous"));
        notebook.addCell(linkedCell("same.rq", "previous"));

        new LinkedQueryFiles().load(notebook, notebookFile);

        assertEquals("ASK {}", notebook.cells().get(0).value());
        assertEquals("ASK {}", notebook.cells().get(1).value());
    }

    @Test
    void savesOnlyOneRecoveryCopyForIdenticalLinkedCellsAndDoesNotDuplicateOnRepeatedSaves() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("same.rq");
        Files.writeString(queryFile, "ASK {}");
        Notebook notebook = Notebook.empty();
        notebook.addCell(linkedCell("same.rq", "previous"));
        notebook.addCell(linkedCell("same.rq", "previous"));
        LinkedQueryFiles linkedFiles = new LinkedQueryFiles();
        linkedFiles.load(notebook, notebookFile);
        notebook.cells().forEach(cell -> cell.setValue("SELECT * WHERE {}"));

        linkedFiles.save(notebook, notebookFile);
        linkedFiles.save(notebook, notebookFile);

        assertEquals("ASK {}", Files.readString(queryFile));
        assertEquals(1, recoveryFiles().size());
        assertEquals("SELECT * WHERE {}", Files.readString(recoveryFiles().get(0)));
    }

    @Test
    void rejectsConflictingEditsForDuplicateLinkedPathsWithoutCreatingRecoveryFiles() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("same.rq");
        Files.writeString(queryFile, "ASK {}");
        Notebook notebook = Notebook.empty();
        notebook.addCell(linkedCell("same.rq", "first"));
        notebook.addCell(linkedCell("same.rq", "second"));
        LinkedQueryFiles linkedFiles = new LinkedQueryFiles();
        linkedFiles.load(notebook, notebookFile);
        notebook.cells().get(0).setValue("SELECT * WHERE {}");
        notebook.cells().get(1).setValue("CONSTRUCT {} WHERE {}");

        assertThrows(LinkedFileConflictException.class, () -> linkedFiles.save(notebook, notebookFile));

        assertEquals("ASK {}", Files.readString(queryFile));
        assertTrue(recoveryFiles().isEmpty());
    }

    @Test
    void refusesToTreatTheNotebookAsItsOwnLinkedQueryFile() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.rq");
        Files.writeString(notebookFile, "notebook contents");
        Notebook notebook = linkedNotebook("notebook.rq", "SELECT * WHERE {}");

        assertThrows(LinkedFileConflictException.class,
                () -> new LinkedQueryFiles().load(notebook, notebookFile));
    }

    @Test
    void exportsMarkdownAndLinkedSparqlCells() {
        Notebook notebook = Notebook.empty();
        notebook.addCell(NotebookCell.markdown("# Title\n"));
        NotebookCell query = NotebookCell.sparql("# from file query.rq\nSELECT * WHERE {}\n");
        query.setLinkedFile("query.rq");
        notebook.addCell(query);

        String markdown = new MarkdownExporter().export(notebook);

        assertEquals("# Title\n\n\n```sparql\nSELECT * WHERE {}\n\n```\n", markdown);
    }

    @Test
    void placesMarkdownExportBesideNotebookWithTheSameBaseName() {
        Path notebookFile = temporaryDirectory.resolve("example.sparqlbook");

        assertEquals(temporaryDirectory.resolve("example.md"), MarkdownExporter.defaultOutputPath(notebookFile));
    }

    private static Notebook linkedNotebook(String file, String value) {
        Notebook notebook = Notebook.empty();
        notebook.addCell(linkedCell(file, value));
        return notebook;
    }

    private static NotebookCell linkedCell(String file, String value) {
        NotebookCell cell = NotebookCell.sparql(value);
        cell.setLinkedFile(file);
        return cell;
    }

    private java.util.List<Path> recoveryFiles() throws IOException {
        try (var files = Files.walk(temporaryDirectory)) {
            return files.filter(path -> path.getFileName().toString().startsWith("sparql-notebook-recovery-"))
                    .toList();
        }
    }
}