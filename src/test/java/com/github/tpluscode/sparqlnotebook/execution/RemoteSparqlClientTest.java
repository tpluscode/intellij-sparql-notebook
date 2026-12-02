package com.github.tpluscode.sparqlnotebook.execution;

import com.github.tpluscode.sparqlnotebook.connection.RemoteConnection;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteSparqlClientTest {
    @Test
    void postsAskAndParsesTrueResult() throws Exception {
        try (MockEndpoint endpoint = new MockEndpoint(200, "{\"head\":{},\"boolean\":true}")) {
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

            assertTrue(client.testConnection(endpoint.connection(), null));
            assertEquals("POST", endpoint.method.get());
            assertEquals("query=ASK {}", URLDecoder.decode(endpoint.body.get(), StandardCharsets.UTF_8));
            assertTrue(endpoint.contentType.get().startsWith("application/x-www-form-urlencoded"));
            assertTrue(endpoint.accept.get().contains("application/sparql-results+json"));
        }
    }

    @Test
    void acceptsFalseAskResultAsSuccessfulConnection() throws Exception {
        try (MockEndpoint endpoint = new MockEndpoint(200, "{\"head\":{},\"boolean\":false}")) {
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

            assertFalse(client.testConnection(endpoint.connection(), null));
        }
    }

    @Test
    void sendsBasicAuthenticationWithoutLoggingCredentials() throws Exception {
        try (MockEndpoint endpoint = new MockEndpoint(200, "{\"boolean\":true}")) {
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));
            String expected = "Basic " + Base64.getEncoder().encodeToString("alice:secret".getBytes(StandardCharsets.UTF_8));

            assertTrue(client.testConnection(endpoint.connection("alice"), "secret"));
            assertEquals(expected, endpoint.authorization.get());
        }
    }

    @Test
    void rejectsMalformedAndNonBooleanResponses() throws Exception {
        for (String body : new String[]{"not-json", "{\"boolean\":\"true\"}", "{\"head\":{}}"}) {
            try (MockEndpoint endpoint = new MockEndpoint(200, body)) {
                RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

                IOException exception = assertThrows(IOException.class,
                        () -> client.testConnection(endpoint.connection(), null));
                assertTrue(exception.getMessage().contains("invalid SPARQL ASK response"));
            }
        }
    }

    @Test
    void reportsHttpErrorsWithoutIncludingResponseBodies() throws Exception {
        try (MockEndpoint endpoint = new MockEndpoint(401, "credential-leak-marker")) {
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

            IOException exception = assertThrows(IOException.class,
                    () -> client.testConnection(endpoint.connection(), null));
            assertTrue(exception.getMessage().contains("HTTP 401"));
            assertFalse(exception.getMessage().contains("credential-leak-marker"));
        }
    }

    @Test
    void doesNotFollowRedirects() throws Exception {
        try (MockEndpoint endpoint = new MockEndpoint(302, "", "/redirect-target")) {
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

            IOException exception = assertThrows(IOException.class,
                    () -> client.testConnection(endpoint.connection("alice"), "secret"));
            assertTrue(exception.getMessage().contains("HTTP 302"));
            assertEquals(0, endpoint.redirectTargetRequests.get());
        }
    }

    @Test
    void reportsRequestTimeout() throws Exception {
        try (MockEndpoint endpoint = new MockEndpoint(200, "{\"boolean\":true}", null, 300)) {
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofMillis(50));

            IOException exception = assertThrows(IOException.class,
                    () -> client.testConnection(endpoint.connection(), null));
            assertTrue(exception.getMessage().contains("timed out"));
        }
    }

    @Test
    void postsQueriesAsFormDataAndReturnsTheRawResult() throws Exception {
        String query = "SELECT * WHERE { ?s ?p ?o }";
        try (MockEndpoint endpoint = new MockEndpoint(200, "{\"results\":{\"bindings\":[]}}")) {
            RemoteConnection connection = endpoint.connection();
            CellEndpointResolver.Resolution resolution = new CellEndpointResolver().resolve(query, connection);
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

            RemoteSparqlClient.Result result = client.execute(resolution, connection, query, null);

            assertEquals("POST", endpoint.method.get());
            assertEquals("query=" + query, URLDecoder.decode(endpoint.body.get(), StandardCharsets.UTF_8));
            assertTrue(endpoint.contentType.get().startsWith("application/x-www-form-urlencoded"));
            assertTrue(endpoint.accept.get().contains("application/sparql-results+json"));
            assertEquals("{\"results\":{\"bindings\":[]}}", result.body());
        }
    }

    @Test
    void postsUpdatesToTheConfiguredUpdateEndpoint() throws Exception {
        String update = "INSERT DATA { <urn:s> <urn:p> <urn:o> }";
        try (MockEndpoint endpoint = new MockEndpoint(204, "")) {
            RemoteConnection connection = RemoteConnection.create("Test", endpoint.connection().queryEndpoint(),
                    endpoint.connection().queryEndpoint(), "alice");
            CellEndpointResolver.Resolution resolution = new CellEndpointResolver().resolve(update, connection);
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

            RemoteSparqlClient.Result result = client.execute(resolution, connection, update, "secret");
            String expected = "Basic " + Base64.getEncoder().encodeToString("alice:secret".getBytes(StandardCharsets.UTF_8));

            assertEquals("POST", endpoint.method.get());
            assertEquals(update, endpoint.body.get());
            assertTrue(endpoint.contentType.get().startsWith("application/sparql-update"));
            assertEquals(expected, endpoint.authorization.get());
            assertEquals(SparqlOperationClassifier.Operation.UPDATE, result.operation());
        }
    }

    @Test
    void doesNotSendSavedCredentialsToCellEndpointOverrides() throws Exception {
        try (MockEndpoint endpoint = new MockEndpoint(200, "{\"results\":{\"bindings\":[]}}")) {
            RemoteConnection connection = endpoint.connection("alice");
            String query = "# [endpoint=" + connection.queryEndpoint() + "]\nSELECT * WHERE { ?s ?p ?o }";
            CellEndpointResolver.Resolution resolution = new CellEndpointResolver().resolve(query, connection);
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

            client.execute(resolution, connection, query, "secret");

            assertNull(endpoint.authorization.get());
        }
    }

    @Test
    void reportsExecutionHttpErrorsWithoutIncludingResponseBodies() throws Exception {
        try (MockEndpoint endpoint = new MockEndpoint(500, "private-server-error")) {
            String query = "ASK { ?s ?p ?o }";
            RemoteConnection connection = endpoint.connection();
            CellEndpointResolver.Resolution resolution = new CellEndpointResolver().resolve(query, connection);
            RemoteSparqlClient client = new RemoteSparqlClient(Duration.ofSeconds(1), Duration.ofSeconds(1));

            IOException exception = assertThrows(IOException.class,
                    () -> client.execute(resolution, connection, query, null));

            assertTrue(exception.getMessage().contains("HTTP 500"));
            assertFalse(exception.getMessage().contains("private-server-error"));
        }
    }

    private static final class MockEndpoint implements AutoCloseable {
        private final HttpServer server;
        private final AtomicReference<String> method = new AtomicReference<>();
        private final AtomicReference<String> body = new AtomicReference<>();
        private final AtomicReference<String> contentType = new AtomicReference<>("");
        private final AtomicReference<String> accept = new AtomicReference<>("");
        private final AtomicReference<String> authorization = new AtomicReference<>();
        private final AtomicInteger redirectTargetRequests = new AtomicInteger();
        private final int status;
        private final String responseBody;
        private final String redirectLocation;
        private final long delayMillis;

        private MockEndpoint(int status, String responseBody) throws IOException {
            this(status, responseBody, null, 0);
        }

        private MockEndpoint(int status, String responseBody, String redirectLocation) throws IOException {
            this(status, responseBody, redirectLocation, 0);
        }

        private MockEndpoint(int status, String responseBody, String redirectLocation, long delayMillis) throws IOException {
            this.status = status;
            this.responseBody = responseBody;
            this.redirectLocation = redirectLocation;
            this.delayMillis = delayMillis;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/sparql", this::handleQuery);
            server.createContext("/redirect-target", exchange -> {
                redirectTargetRequests.incrementAndGet();
                respond(exchange, 200, "{\"boolean\":true}");
            });
            server.start();
        }

        private void handleQuery(HttpExchange exchange) throws IOException {
            method.set(exchange.getRequestMethod());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            accept.set(exchange.getRequestHeaders().getFirst("Accept"));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            if (redirectLocation != null) {
                exchange.getResponseHeaders().set("Location", redirectLocation);
            }
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            respond(exchange, status, responseBody);
        }

        private void respond(HttpExchange exchange, int responseStatus, String response) throws IOException {
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/sparql-results+json; charset=utf-8");
            exchange.sendResponseHeaders(responseStatus, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }

        private RemoteConnection connection() {
            return connection("");
        }

        private RemoteConnection connection(String username) {
            return RemoteConnection.create("Test", "http://127.0.0.1:" + server.getAddress().getPort() + "/sparql",
                    "", username);
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}