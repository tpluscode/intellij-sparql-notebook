package com.github.tpluscode.sparqlnotebook.execution;

import org.apache.jena.query.Dataset;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ResultSetFormatter;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.rdf.model.Model;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public final class LocalRdfQueryService {
    private static final String SPARQL_RESULTS_JSON = "application/sparql-results+json";
    private static final String TURTLE = "text/turtle";

    private final LocalRdfDatasetLoader datasetLoader;
    private final SparqlOperationClassifier classifier;

    public LocalRdfQueryService() {
        this(new LocalRdfDatasetLoader(), new SparqlOperationClassifier());
    }

    LocalRdfQueryService(LocalRdfDatasetLoader datasetLoader, SparqlOperationClassifier classifier) {
        this.datasetLoader = Objects.requireNonNull(datasetLoader, "datasetLoader");
        this.classifier = Objects.requireNonNull(classifier, "classifier");
    }

    public Result execute(String sparql, List<Path> sourceFiles) throws IOException {
        return execute(sparql, sourceFiles, false);
    }

    public Result execute(String sparql, List<Path> sourceFiles, boolean useDefaultGraphAsUnion) throws IOException {
        SparqlOperationClassifier.Operation operation = classifier.classify(sparql);
        if (operation == SparqlOperationClassifier.Operation.UPDATE) {
            throw new IllegalArgumentException("Local RDF updates are not supported");
        }

        Query query = QueryFactory.create(sparql);
        Dataset dataset = datasetLoader.load(sourceFiles);
        try {
            if (useDefaultGraphAsUnion) {
                Model unionDefaultGraph = dataset.getDefaultModel().union(dataset.getUnionModel());
                dataset.setDefaultModel(unionDefaultGraph);
                unionDefaultGraph.close();
            }
            try (QueryExecution execution = QueryExecutionFactory.create(query, dataset)) {
                return executeQuery(query, execution);
            }
        } finally {
            dataset.close();
        }
    }

    private static Result executeQuery(Query query, QueryExecution execution) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (query.isSelectType()) {
            ResultSetFormatter.outputAsJSON(output, execution.execSelect());
            return new Result(SparqlOperationClassifier.Operation.QUERY, SPARQL_RESULTS_JSON,
                    output.toString(StandardCharsets.UTF_8));
        }
        if (query.isAskType()) {
            ResultSetFormatter.outputAsJSON(output, execution.execAsk());
            return new Result(SparqlOperationClassifier.Operation.QUERY, SPARQL_RESULTS_JSON,
                    output.toString(StandardCharsets.UTF_8));
        }

        Model result = query.isConstructType() ? execution.execConstruct() : execution.execDescribe();
        try {
            StringWriter turtle = new StringWriter();
            RDFDataMgr.write(turtle, result, Lang.TURTLE);
            return new Result(SparqlOperationClassifier.Operation.QUERY, TURTLE, turtle.toString());
        } finally {
            result.close();
        }
    }

    public record Result(SparqlOperationClassifier.Operation operation, String contentType, String body) {
        public Result {
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(contentType, "contentType");
            Objects.requireNonNull(body, "body");
        }
    }
}