package com.github.tpluscode.sparqlnotebook.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalRdfQueryServiceTest {
    private static final String TRIPLE = "<https://example.org/alice> <https://example.org/name> \"Alice\" .";

    @TempDir
    Path temporaryDirectory;

    private final LocalRdfQueryService queryService = new LocalRdfQueryService();

    @Test
    void executesSelectAndAskAsSparqlJson() throws Exception {
        Path source = writeRdf("people.ttl", TRIPLE);

        LocalRdfQueryService.Result select = queryService.execute(
                "SELECT ?name WHERE { <https://example.org/alice> <https://example.org/name> ?name }", List.of(source));
        LocalRdfQueryService.Result ask = queryService.execute(
                "ASK { <https://example.org/alice> <https://example.org/name> \"Alice\" }", List.of(source));

        assertEquals("application/sparql-results+json", select.contentType());
        assertTrue(select.body().contains("Alice"));
        assertTrue(askResult(ask));
    }

    @Test
    void executesConstructAndDescribeAsTurtle() throws Exception {
        Path source = writeRdf("people.ttl", TRIPLE);

        LocalRdfQueryService.Result construct = queryService.execute(
                "CONSTRUCT { <https://example.org/alice> <https://example.org/label> ?name } "
                        + "WHERE { <https://example.org/alice> <https://example.org/name> ?name }",
                List.of(source));
        LocalRdfQueryService.Result describe = queryService.execute(
                "DESCRIBE <https://example.org/alice>", List.of(source));

        assertEquals("text/turtle", construct.contentType());
        assertTrue(construct.body().contains("/label"));
        assertEquals("text/turtle", describe.contentType());
        assertTrue(describe.body().contains("/name"));
    }

    @Test
    void loadsEveryUpstreamSupportedRdfFormat() throws Exception {
        List<SourceFixture> fixtures = List.of(
                new SourceFixture("source.ttl", TRIPLE, false),
                new SourceFixture("source.nt", TRIPLE, false),
                new SourceFixture("source.rdf", "<?xml version=\"1.0\"?><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" xmlns:ex=\"https://example.org/\"><rdf:Description rdf:about=\"https://example.org/alice\"><ex:name rdf:resource=\"https://example.org/person\"/></rdf:Description></rdf:RDF>", false),
                new SourceFixture("source.trig", "<https://example.org/people> { "
                        + "<https://example.org/alice> <https://example.org/name> \"Alice\" . }", true),
                new SourceFixture("source.nq", "<https://example.org/alice> <https://example.org/name> "
                        + "\"Alice\" <https://example.org/people> .", true));

        for (SourceFixture fixture : fixtures) {
            Path source = writeRdf(fixture.name(), fixture.content());
            String pattern = fixture.namedGraph()
                    ? "ASK { GRAPH <https://example.org/people> { <https://example.org/alice> ?p ?o } }"
                    : "ASK { <https://example.org/alice> ?p ?o }";

            LocalRdfQueryService.Result result = queryService.execute(pattern, List.of(source));

            assertTrue(askResult(result), fixture.name());
        }
    }

    @Test
    void combinesMultipleFilesAndRetainsNamedGraphs() throws Exception {
        Path first = writeRdf("first.ttl", "<https://example.org/alice> <https://example.org/name> \"Alice\" .");
        Path second = writeRdf("second.ttl", "<https://example.org/bob> <https://example.org/name> \"Bob\" .");
        Path namedGraph = writeRdf("named.trig", "<https://example.org/people> { "
                + "<https://example.org/carol> <https://example.org/name> \"Carol\" . }");

        LocalRdfQueryService.Result merged = queryService.execute(
                "SELECT ?name WHERE { ?s <https://example.org/name> ?name }", List.of(first, second, namedGraph));
        LocalRdfQueryService.Result graph = queryService.execute(
                "ASK { GRAPH <https://example.org/people> { <https://example.org/carol> "
                        + "<https://example.org/name> \"Carol\" } }", List.of(namedGraph));

        assertTrue(merged.body().contains("Alice"));
        assertTrue(merged.body().contains("Bob"));
        assertTrue(askResult(graph));
    }

    @Test
    void canExposeTheUnionOfDefaultAndNamedGraphsAsTheDefaultGraph() throws Exception {
        Path defaultGraph = writeRdf("default.ttl", "<https://example.org/default> "
                + "<https://example.org/name> \"Default\" .");
        Path namedGraph = writeRdf("named.trig", "<https://example.org/people> { "
                + "<https://example.org/named> <https://example.org/name> \"Named\" . }");

        LocalRdfQueryService.Result result = queryService.execute(
                "SELECT ?name WHERE { ?s <https://example.org/name> ?name }", List.of(defaultGraph, namedGraph), true);

        assertTrue(result.body().contains("Default"));
        assertTrue(result.body().contains("Named"));
    }

    @Test
    void rejectsLocalUpdatesAndMalformedRdfInsteadOfReturningAnEmptyDataset() throws Exception {
        Path invalid = writeRdf("invalid.ttl", "not valid Turtle");

        IllegalArgumentException update = assertThrows(IllegalArgumentException.class,
                () -> queryService.execute("INSERT DATA { <https://example.org/s> "
                        + "<https://example.org/p> <https://example.org/o> }", List.of(invalid)));
        IOException parse = assertThrows(IOException.class,
                () -> queryService.execute("ASK {}", List.of(invalid)));

        assertEquals("Local RDF updates are not supported", update.getMessage());
        assertTrue(parse.getMessage().contains("Could not parse local RDF source"));
        assertFalse(parse.getMessage().contains(temporaryDirectory.toString()));
    }

    private Path writeRdf(String name, String content) throws IOException {
        return Files.writeString(temporaryDirectory.resolve(name), content);
    }

    private static boolean askResult(LocalRdfQueryService.Result result) throws IOException {
        return new ObjectMapper().readTree(result.body()).path("boolean").asBoolean();
    }

    private record SourceFixture(String name, String content, boolean namedGraph) {
    }
}