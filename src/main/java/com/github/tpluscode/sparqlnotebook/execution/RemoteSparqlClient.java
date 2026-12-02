package com.github.tpluscode.sparqlnotebook.execution;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tpluscode.sparqlnotebook.connection.RemoteConnection;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

public final class RemoteSparqlClient {
    private static final String ASK_QUERY = "ASK {}";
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
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(URI.create(connection.queryEndpoint()))
                .timeout(requestTimeout)
                .header("Accept", "application/sparql-results+json")
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString("query=" + java.net.URLEncoder.encode(ASK_QUERY,
                        StandardCharsets.UTF_8), StandardCharsets.UTF_8));

        if (password != null) {
            String credentials = connection.username() + ":" + password;
            String encodedCredentials = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
            requestBuilder.header("Authorization", "Basic " + encodedCredentials);
        }

        HttpResponse<String> response;
        try {
            response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new IOException("Query endpoint request timed out");
        } catch (IOException e) {
            throw new IOException("Could not reach query endpoint");
        }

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
}