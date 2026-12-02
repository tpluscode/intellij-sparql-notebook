package com.github.tpluscode.sparqlnotebook.execution;

import org.apache.jena.query.QueryFactory;
import org.apache.jena.update.UpdateFactory;

public final class SparqlOperationClassifier {
    public Operation classify(String sparql) {
        try {
            QueryFactory.create(sparql);
            return Operation.QUERY;
        } catch (RuntimeException queryParseException) {
            try {
                UpdateFactory.create(sparql);
                return Operation.UPDATE;
            } catch (RuntimeException updateParseException) {
                throw new IllegalArgumentException("Invalid SPARQL query or update");
            }
        }
    }

    public enum Operation {
        QUERY,
        UPDATE
    }
}