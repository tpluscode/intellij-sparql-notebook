package com.github.tpluscode.sparqlnotebook.execution;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tpluscode.sparqlnotebook.connection.RemoteConnection;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

public final class RemoteSparqlClient {
    private static final String ASK_QUERY = "ASK {}";
    private static final String QUERY_ACCEPT = "application/sparql-results+json, application/sparql-results+xml, "
            + "text/turtle, application/rdf+xml, application/n-triples, application/n-quads, */*;q=0.1";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public RemoteSparqlClient() {
        this(Duration.ofSeconds(10), Duration.ofSeconds(20));
    }

    RemoteSparqlClient(Duration connectTimeout, Duration requestTimeout) {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.requestTimeout = requestTimeout;
    }

    public boolean testConnection(RemoteConnection connection, String password) throws IOException, InterruptedException {
        HttpResponse<String> response = send(URI.create(connection.queryEndpoint()),
                SparqlOperationClassifier.Operation.QUERY, ASK_QUERY, connection.username(), password);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Query endpoint returned HTTP " + response.statusCode());
        }

        JsonNode result;
        try {
            result = OBJECT_MAPPER.readTree(response.body());
        } catch (JsonProcessingException e) {
            throw new IOException("Query endpoint returned an invalid SPARQL ASK response");
        }
        JsonNode booleanResult = result == null ? null : result.get("boolean");
        if (booleanResult == null || !booleanResult.isBoolean()) {
            throw new IOException("Query endpoint returned an invalid SPARQL ASK response");
        }
        return booleanResult.booleanValue();
    }

    public Result execute(CellEndpointResolver.Resolution resolution, RemoteConnection connection,
                          String sparql, String password) throws IOException, InterruptedException {
        String username = resolution.useConnectionCredentials() && connection != null ? connection.username() : "";
        String credential = resolution.useConnectionCredentials() ? password : null;
        HttpResponse<String> response = send(resolution.endpoint(), resolution.operation(), sparql, username, credential);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("SPARQL endpoint returned HTTP " + response.statusCode());
        }
        return new Result(resolution.operation(), response.headers().firstValue("Content-Type").orElse(""),
                response.body());
    }

    private HttpResponse<String> send(URI endpoint, SparqlOperationClassifier.Operation operation, String sparql,
                                     String username, String password) throws IOException, InterruptedException {
        boolean update = operation == SparqlOperationClassifier.Operation.UPDATE;
        String contentType = update
                ? "application/sparql-update; charset=UTF-8"
                : "application/x-www-form-urlencoded; charset=UTF-8";
        String body = update
                ? sparql
                : "query=" + URLEncoder.encode(sparql, StandardCharsets.UTF_8);
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(endpoint)
                .timeout(requestTimeout)
                .header("Accept", update ? "*/*" : QUERY_ACCEPT)
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));

        if (password != null && !password.isEmpty() && username != null && !username.isBlank()) {
            String credentials = username + ":" + password;
            String encodedCredentials = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
            requestBuilder.header("Authorization", "Basic " + encodedCredentials);
        }

        try {
            return httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new IOException("SPARQL endpoint request timed out");
        } catch (IOException e) {
            throw new IOException("Could not reach SPARQL endpoint");
        }
    }

    public record Result(SparqlOperationClassifier.Operation operation, String contentType, String body) {
        public Result {
            if (operation == null || contentType == null || body == null) {
                throw new IllegalArgumentException("SPARQL execution result fields are required");
            }
        }
    }
}