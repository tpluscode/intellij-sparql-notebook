package com.github.tpluscode.sparqlnotebook.execution;

import com.github.tpluscode.sparqlnotebook.connection.RemoteConnection;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CellEndpointResolver {
    private static final Pattern ENDPOINT_COMMENT = Pattern.compile(
            "(?m)^[\\t ]*#[\\t ]*\\[endpoint=([^\\]\\r\\n]+)]");
    private final SparqlOperationClassifier classifier = new SparqlOperationClassifier();

    public Resolution resolve(String sparql, RemoteConnection connection) {
        Objects.requireNonNull(sparql, "sparql");
        SparqlOperationClassifier.Operation operation = classifier.classify(sparql);
        List<String> overrides = endpointOverrides(sparql);
        if (!overrides.isEmpty()) {
            boolean hasRemote = overrides.stream().anyMatch(CellEndpointResolver::isRemoteEndpoint);
            boolean hasLocal = overrides.stream().anyMatch(endpoint -> !isRemoteEndpoint(endpoint));
            if (hasRemote && hasLocal) {
                throw new IllegalArgumentException("A cell cannot mix remote and local endpoint overrides");
            }
            if (hasLocal) {
                throw new IllegalArgumentException("Local RDF endpoint overrides are not supported yet");
            }
            String endpoint = RemoteConnection.validateEndpoint(overrides.get(0), false, "Cell endpoint");
            return new Resolution(URI.create(endpoint), operation, false);
        }

        if (connection == null) {
            throw new IllegalArgumentException("Select a remote connection for this notebook");
        }
        String endpoint = operation == SparqlOperationClassifier.Operation.QUERY
                ? connection.queryEndpoint()
                : connection.updateEndpoint();
        if (endpoint.isEmpty()) {
            throw new IllegalArgumentException("No update endpoint is configured for this connection");
        }
        return new Resolution(URI.create(endpoint), operation, true);
    }

    private static List<String> endpointOverrides(String sparql) {
        List<String> endpoints = new ArrayList<>();
        Matcher matcher = ENDPOINT_COMMENT.matcher(sparql);
        while (matcher.find()) {
            endpoints.add(matcher.group(1).trim());
        }
        return endpoints;
    }

    private static boolean isRemoteEndpoint(String endpoint) {
        try {
            String scheme = URI.create(endpoint).getScheme();
            return scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public record Resolution(URI endpoint, SparqlOperationClassifier.Operation operation,
                             boolean useConnectionCredentials) {
        public Resolution {
            Objects.requireNonNull(endpoint, "endpoint");
            Objects.requireNonNull(operation, "operation");
        }
    }
}