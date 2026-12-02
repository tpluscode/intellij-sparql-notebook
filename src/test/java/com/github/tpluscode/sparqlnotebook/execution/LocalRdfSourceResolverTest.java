package com.github.tpluscode.sparqlnotebook.execution;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalRdfSourceResolverTest {
    @TempDir
    Path temporaryDirectory;

    private final LocalRdfSourceResolver resolver = new LocalRdfSourceResolver();

    @Test
    void resolvesRelativeAndAbsolutePaths() throws Exception {
        Path notebook = Files.createFile(temporaryDirectory.resolve("example.sparqlbook"));
        Path rdfFile = Files.writeString(temporaryDirectory.resolve("data.ttl"), "");

        assertEquals(List.of(rdfFile), resolver.resolve("data.ttl", notebook));
        assertEquals(List.of(rdfFile), resolver.resolve(rdfFile.toString(), notebook));
    }

    @Test
    void expandsFileGlobsAndBracePatternsDeterministically() throws Exception {
        Path notebook = Files.createFile(temporaryDirectory.resolve("example.sparqlbook"));
        Path first = Files.writeString(temporaryDirectory.resolve("a.ttl"), "");
        Path second = Files.writeString(temporaryDirectory.resolve("b.nt"), "");
        Files.writeString(temporaryDirectory.resolve("ignored.json"), "");

        assertEquals(List.of(first), resolver.resolve("*.ttl", notebook));
        assertEquals(List.of(first, second), resolver.resolve("{a.ttl,b.nt}", notebook));
    }

    @Test
    void expandsPatternsInRelativeDirectoryComponents() throws Exception {
        Path notebook = Files.createFile(temporaryDirectory.resolve("example.sparqlbook"));
        Path rdfDirectory = Files.createDirectory(temporaryDirectory.resolve("rdf"));
        Path nested = Files.createDirectory(rdfDirectory.resolve("nested"));
        Path match = Files.writeString(nested.resolve("data.ttl"), "");

        assertEquals(List.of(match), resolver.resolve("rdf/**/data.ttl", notebook));
    }

    @Test
    void rejectsMissingSourcesAndUnsupportedFormats() throws Exception {
        Path notebook = Files.createFile(temporaryDirectory.resolve("example.sparqlbook"));
        Path unsupported = Files.writeString(temporaryDirectory.resolve("data.json"), "{}");

        IOException missing = assertThrows(IOException.class, () -> resolver.resolve("missing.ttl", notebook));
        IOException format = assertThrows(IOException.class, () -> resolver.resolve(unsupported.toString(), notebook));

        assertTrue(missing.getMessage().contains("Local RDF source does not exist"));
        assertTrue(format.getMessage().contains("Unsupported local RDF file format"));
    }
}