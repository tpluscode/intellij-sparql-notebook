package com.github.tpluscode.sparqlnotebook.connection;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteConnectionSettingsTest {
    @Test
    void acceptsHttpAndHttpsEndpointsAndOptionalUpdateEndpoint() {
        RemoteConnection http = RemoteConnection.create("Local", "http://localhost:3030/query", "", "user");
        RemoteConnection https = RemoteConnection.create("Remote", "https://example.test/sparql", null, "");

        assertEquals("http://localhost:3030/query", http.queryEndpoint());
        assertEquals("", http.updateEndpoint());
        assertEquals("https://example.test/sparql", https.queryEndpoint());
        assertEquals("", https.updateEndpoint());
    }

    @Test
    void rejectsInvalidEndpointSchemesAndEmbeddedCredentials() {
        assertThrows(IllegalArgumentException.class,
                () -> RemoteConnection.create("Bad", "file:///tmp/query", "", ""));
        assertThrows(IllegalArgumentException.class,
                () -> RemoteConnection.create("Bad", "https://user:secret@example.test/query", "", ""));
        assertThrows(IllegalArgumentException.class,
                () -> RemoteConnection.create("Bad", "https://example.test/query#fragment", "", ""));
        assertThrows(IllegalArgumentException.class,
                () -> RemoteConnection.create("Bad", "not a URL", "", ""));
    }

    @Test
    void rejectsDuplicateConnectionIdsAndCaseInsensitiveNames() {
        RemoteConnectionSettings settings = new RemoteConnectionSettings();
        RemoteConnection first = new RemoteConnection("one", "Local", "http://localhost/query", "", "");
        RemoteConnection duplicateId = new RemoteConnection("one", "Other", "http://localhost/other", "", "");
        RemoteConnection duplicateName = new RemoteConnection("two", "local", "http://localhost/third", "", "");

        assertThrows(IllegalArgumentException.class, () -> settings.replaceAll(List.of(first, duplicateId)));
        assertThrows(IllegalArgumentException.class, () -> settings.replaceAll(List.of(first, duplicateName)));
    }

    @Test
    void persistentStateKeepsStableConnectionIdentityWithoutPasswordFields() throws Exception {
        RemoteConnection original = new RemoteConnection("stable-id", "Original name",
                "https://example.test/query", "https://example.test/update", "alice");
        RemoteConnection renamed = new RemoteConnection(original.id(), "Renamed",
                original.queryEndpoint(), original.updateEndpoint(), original.username());
        RemoteConnectionSettings settings = new RemoteConnectionSettings();
        settings.replaceAll(List.of(original));

        String serializedState = new ObjectMapper().writeValueAsString(settings.getState());
        RemoteConnectionSettings restored = new RemoteConnectionSettings();
        restored.loadState(settings.getState());

        assertTrue(serializedState.contains("alice"));
        assertFalse(serializedState.contains("password"));
        assertEquals(List.of(original), restored.getConnections());
        assertEquals(RemoteConnectionCredentials.serviceNameFor(original.id()),
                RemoteConnectionCredentials.serviceNameFor(renamed.id()));
        assertNotEquals(RemoteConnectionCredentials.serviceNameFor(original.id()),
                RemoteConnectionCredentials.serviceNameFor("different-id"));
    }
}