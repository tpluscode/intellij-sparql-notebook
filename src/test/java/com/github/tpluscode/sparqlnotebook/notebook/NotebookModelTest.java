package com.github.tpluscode.sparqlnotebook.notebook;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void loadsLinkedQueryFilesWithoutReplacingDivergentNotebookContents() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("queries/query.rq");
        Files.createDirectories(queryFile.getParent());
        Files.writeString(queryFile, "SELECT * WHERE { ?s ?p ?o }");
        Notebook notebook = linkedNotebook("queries/query.rq", "outdated notebook copy");
        LinkedQueryFiles linkedFiles = new LinkedQueryFiles();

        linkedFiles.load(notebook, notebookFile);

        assertEquals("outdated notebook copy", notebook.cells().get(0).value());
        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                linkedFiles.decide(notebook.cells().get(0), notebookFile, Files.readString(queryFile)));
        assertEquals("SELECT * WHERE { ?s ?p ?o }", Files.readString(queryFile));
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
    void attachingAChangedQueryPreservesItsPriorSynchronizationBaseline() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("query.rq");
        Files.writeString(queryFile, "baseline");
        Notebook notebook = linkedNotebook("query.rq", "baseline");
        LinkedQueryFiles links = new LinkedQueryFiles();
        links.load(notebook, notebookFile);

        Files.writeString(queryFile, "query side edit");
        NotebookCell newCell = NotebookCell.sparql("draft");
        links.attach(newCell, notebookFile, "query.rq");

        assertEquals("query side edit", newCell.value());
        assertEquals("baseline", links.synchronizedContents(queryFile));
        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                links.decide(notebook.cells().get(0), notebookFile, "query side edit"));
    }

    @Test
    void reattachingTheSameChangedFilePreservesNotebookEditsForMerge() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("query.rq");
        Files.writeString(queryFile, "baseline");
        Notebook notebook = linkedNotebook("query.rq", "baseline");
        NotebookCell cell = notebook.cells().get(0);
        LinkedQueryFiles links = new LinkedQueryFiles();
        links.load(notebook, notebookFile);
        cell.setValue("notebook side edit");
        Files.writeString(queryFile, "query side edit");

        links.attach(cell, notebookFile, "query.rq");

        assertEquals("notebook side edit", cell.value());
        assertEquals("baseline", links.synchronizedContents(queryFile));
        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                links.decide(cell, notebookFile, "query side edit"));
    }

    @Test
    void attachUsesCurrentDocumentContentsAndRetainsAnExistingBaseline() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("query.rq");
        Files.writeString(queryFile, "saved contents");
        Notebook notebook = linkedNotebook("query.rq", "saved contents");
        LinkedQueryFiles links = new LinkedQueryFiles();
        links.load(notebook, notebookFile);
        NotebookCell newCell = NotebookCell.sparql("draft");

        links.attach(newCell, notebookFile, "query.rq", "unsaved document contents");

        assertEquals("unsaved document contents", newCell.value());
        assertEquals("saved contents", links.synchronizedContents(queryFile));
        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                links.decide(notebook.cells().get(0), notebookFile, "unsaved document contents"));
    }

    @Test
    void storesNotebookRelativeReferencesForNearbyQueriesAndAbsoluteReferencesOtherwise() {
        Path notebookFile = temporaryDirectory.resolve("notebooks/notebook.sparqlbook");
        Path nearbyQuery = temporaryDirectory.resolve("notebooks/queries/query.rq");
        Path outsideQuery = temporaryDirectory.resolve("external/query.rq");

        assertEquals(Path.of("queries", "query.rq").toString(),
                LinkedQueryFiles.referenceFor(notebookFile, nearbyQuery));
        assertEquals(outsideQuery.toAbsolutePath().normalize().toString(),
                LinkedQueryFiles.referenceFor(notebookFile, outsideQuery));
    }

    @Test
    void rejectsUnsupportedLinkExtensionsWithoutChangingCell() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path textFile = temporaryDirectory.resolve("query.txt");
        Files.writeString(textFile, "SELECT * WHERE {}");
        NotebookCell cell = NotebookCell.sparql("original");

        assertThrows(LinkedFileConflictException.class,
                () -> new LinkedQueryFiles().attach(cell, notebookFile, "query.txt"));

        assertEquals("original", cell.value());
        assertNull(cell.linkedFile());
    }

    @Test
    void detectsOneSidedAndConcurrentChangesWithoutWritingEitherSide() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("query.rq");
        Files.writeString(queryFile, "SELECT * WHERE {}");
        Notebook notebook = linkedNotebook("query.rq", "SELECT * WHERE {}");
        LinkedQueryFiles linkedFiles = new LinkedQueryFiles();
        linkedFiles.load(notebook, notebookFile);
        notebook.cells().get(0).setValue("ASK {}");

        assertEquals(LinkedQueryFiles.SyncAction.NOTEBOOK_TO_QUERY,
                linkedFiles.decide(notebook.cells().get(0), notebookFile, "SELECT * WHERE {}"));

        assertEquals("SELECT * WHERE {}", Files.readString(queryFile));
        linkedFiles.markSynchronized(queryFile, "ASK {}");
        assertEquals(LinkedQueryFiles.SyncAction.UNCHANGED,
                linkedFiles.decide(notebook.cells().get(0), notebookFile, "ASK {}"));

        notebook.cells().get(0).setValue("SELECT * WHERE {}");
        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                linkedFiles.decide(notebook.cells().get(0), notebookFile, "CONSTRUCT {} WHERE {}"));
        assertEquals("SELECT * WHERE {}", Files.readString(queryFile));
    }

    @Test
    void detectsQueryOnlyChangesForSynchronizationBackToNotebook() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("query.rq");
        Files.writeString(queryFile, "ASK {}");
        Notebook notebook = linkedNotebook("query.rq", "ASK {}");
        LinkedQueryFiles links = new LinkedQueryFiles();
        links.load(notebook, notebookFile);

        assertEquals(LinkedQueryFiles.SyncAction.QUERY_TO_NOTEBOOK,
                links.decide(notebook.cells().get(0), notebookFile, "SELECT * WHERE {}"));
        assertEquals("ASK {}", notebook.cells().get(0).value());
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
    void preservesNotebookCellsWhenMultipleCellsShareALinkedFile() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Files.writeString(temporaryDirectory.resolve("same.rq"), "ASK {}");
        Notebook notebook = Notebook.empty();
        notebook.addCell(linkedCell("same.rq", "previous"));
        notebook.addCell(linkedCell("same.rq", "previous"));

        LinkedQueryFiles links = new LinkedQueryFiles();
        links.load(notebook, notebookFile);
        assertEquals("previous", notebook.cells().get(0).value());
        assertEquals("previous", notebook.cells().get(1).value());
        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                links.decide(notebook.cells().get(0), notebookFile, "ASK {}"));
        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                links.decide(notebook.cells().get(1), notebookFile, "ASK {}"));
    }

    @Test
    void recordsSynchronizedContentsWithoutCreatingRecoveryFiles() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("same.rq");
        Files.writeString(queryFile, "ASK {}");
        Notebook notebook = linkedNotebook("same.rq", "ASK {}");
        LinkedQueryFiles linkedFiles = new LinkedQueryFiles();
        linkedFiles.load(notebook, notebookFile);

        notebook.cells().get(0).setValue("SELECT * WHERE {}");
        Files.writeString(queryFile, "SELECT * WHERE {}");
        linkedFiles.markSynchronized(queryFile, "SELECT * WHERE {}");
        linkedFiles.markSynchronized(queryFile, "SELECT * WHERE {}");

        assertEquals("SELECT * WHERE {}", Files.readString(queryFile));
        assertTrue(recoveryFiles().isEmpty());
        assertEquals(LinkedQueryFiles.SyncAction.UNCHANGED,
                linkedFiles.decide(notebook.cells().get(0), notebookFile, "SELECT * WHERE {}"));
    }

    @Test
    void keepsUnresolvedConflictsUntilExplicitlySynchronized() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path queryFile = temporaryDirectory.resolve("query.rq");
        Files.writeString(queryFile, "query side");
        Notebook notebook = linkedNotebook("query.rq", "notebook side");
        LinkedQueryFiles linkedFiles = new LinkedQueryFiles();
        linkedFiles.load(notebook, notebookFile);

        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                linkedFiles.decide(notebook.cells().get(0), notebookFile, "query side"));
        assertEquals("notebook side", notebook.cells().get(0).value());
        assertEquals("query side", Files.readString(queryFile));
        linkedFiles.markConflict(queryFile);
        assertEquals(LinkedQueryFiles.SyncAction.MERGE,
                linkedFiles.decide(notebook.cells().get(0), notebookFile, "query side"));
        assertEquals("notebook side", notebook.cells().get(0).value());
        assertEquals("query side", Files.readString(queryFile));

        notebook.cells().get(0).setValue("merged result");
        linkedFiles.markSynchronized(queryFile, "merged result");
        assertEquals(LinkedQueryFiles.SyncAction.UNCHANGED,
                linkedFiles.decide(notebook.cells().get(0), notebookFile, "merged result"));
    }

    @Test
    void doesNotWriteThroughLinkedSymbolicFiles() throws IOException {
        Path notebookFile = temporaryDirectory.resolve("notebook.sparqlbook");
        Path targetFile = temporaryDirectory.resolve("target.rq");
        Path linkedFile = temporaryDirectory.resolve("linked.rq");
        Files.writeString(targetFile, "ASK {}");
        Files.createSymbolicLink(linkedFile, targetFile);
        Notebook notebook = linkedNotebook("linked.rq", "ASK {}");
        LinkedQueryFiles links = new LinkedQueryFiles();
        links.load(notebook, notebookFile);

        Files.writeString(targetFile, "SELECT * WHERE {}");

        assertEquals(LinkedQueryFiles.SyncAction.QUERY_TO_NOTEBOOK,
                links.decide(notebook.cells().get(0), notebookFile, Files.readString(linkedFile)));
        assertTrue(Files.isSymbolicLink(linkedFile));
        assertEquals("SELECT * WHERE {}", Files.readString(targetFile));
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