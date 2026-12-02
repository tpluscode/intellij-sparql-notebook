package com.github.tpluscode.sparqlnotebook.execution;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SparqlOperationClassifierTest {
    private final SparqlOperationClassifier classifier = new SparqlOperationClassifier();

    @Test
    void classifiesQueriesAfterCommentsAndPrefixes() {
        assertEquals(SparqlOperationClassifier.Operation.QUERY,
                classifier.classify("# [endpoint=https://example.org/sparql]\nPREFIX ex: <https://example.org/> SELECT * WHERE { ?s ?p ?o }"));
        assertEquals(SparqlOperationClassifier.Operation.QUERY, classifier.classify("ASK { ?s ?p ?o }"));
        assertEquals(SparqlOperationClassifier.Operation.QUERY,
                classifier.classify("CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }"));
    }

    @Test
    void classifiesPrefixedAndCompoundUpdates() {
        assertEquals(SparqlOperationClassifier.Operation.UPDATE,
                classifier.classify("PREFIX ex: <https://example.org/> INSERT DATA { ex:s ex:p ex:o }"));
        assertEquals(SparqlOperationClassifier.Operation.UPDATE,
                classifier.classify("DELETE WHERE { ?s ?p ?o }; INSERT DATA { <urn:s> <urn:p> <urn:o> }"));
    }

    @Test
    void rejectsInvalidSparqlWithoutLeakingParserDetails() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> classifier.classify("THIS IS NOT SPARQL"));

        assertEquals("Invalid SPARQL query or update", exception.getMessage());
    }
}