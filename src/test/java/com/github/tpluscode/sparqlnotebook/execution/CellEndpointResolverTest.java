package com.github.tpluscode.sparqlnotebook.execution;

import com.github.tpluscode.sparqlnotebook.connection.RemoteConnection;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CellEndpointResolverTest {
    private final CellEndpointResolver resolver = new CellEndpointResolver();
    private final RemoteConnection connection = RemoteConnection.create(
            "Default", "https://query.example/sparql", "https://update.example/sparql", "alice");

    @Test
    void usesNotebookConnectionForQueriesAndConfiguredUpdates() {
        CellEndpointResolver.Resolution query = resolver.resolve("SELECT * WHERE { ?s ?p ?o }", connection);
        CellEndpointResolver.Resolution update = resolver.resolve("INSERT DATA { <urn:s> <urn:p> <urn:o> }", connection);

        assertEquals("https://query.example/sparql", query.endpoint().toString());
        assertEquals(SparqlOperationClassifier.Operation.QUERY, query.operation());
        assertTrue(query.useConnectionCredentials());
        assertEquals("https://update.example/sparql", update.endpoint().toString());
        assertEquals(SparqlOperationClassifier.Operation.UPDATE, update.operation());
        assertTrue(update.useConnectionCredentials());
    }

    @Test
    void requiresAnUpdateEndpointForConfiguredUpdates() {
        RemoteConnection queryOnly = RemoteConnection.create("Query only", "https://query.example/sparql", "", "");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve("CLEAR DEFAULT", queryOnly));

        assertEquals("No update endpoint is configured for this connection", exception.getMessage());
    }

    @Test
    void remoteCellOverrideTakesPrecedenceAndDoesNotUseSavedCredentials() {
        String query = "# [endpoint=https://cell.example/sparql]\nSELECT * WHERE { ?s ?p ?o }";

        CellEndpointResolver.Resolution resolution = resolver.resolve(query, connection);

        assertEquals("https://cell.example/sparql", resolution.endpoint().toString());
        assertFalse(resolution.useConnectionCredentials());
    }

    @Test
    void usesFirstRemoteOverrideWhenSeveralArePresent() {
        String query = "# [endpoint=https://first.example/sparql]\n"
                + "# [endpoint=https://second.example/sparql]\nSELECT * WHERE { ?s ?p ?o }";

        assertEquals("https://first.example/sparql",
                resolver.resolve(query, connection).endpoint().toString());
    }

    @Test
    void rejectsLocalAndMixedEndpointOverridesUntilLocalExecutionExists() {
        IllegalArgumentException local = assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve("# [endpoint=data.ttl]\nSELECT * WHERE { ?s ?p ?o }", connection));
        IllegalArgumentException mixed = assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve("# [endpoint=https://cell.example/sparql]\n"
                        + "# [endpoint=data.ttl]\nSELECT * WHERE { ?s ?p ?o }", connection));

        assertEquals("Local RDF endpoint overrides are not supported yet", local.getMessage());
        assertEquals("A cell cannot mix remote and local endpoint overrides", mixed.getMessage());
    }

    @Test
    void requiresEitherAnOverrideOrNotebookConnection() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve("SELECT * WHERE { ?s ?p ?o }", null));

        assertEquals("Select a remote connection for this notebook", exception.getMessage());
    }
}