package com.github.tpluscode.sparqlnotebook.connection;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@State(name = "SparqlNotebookRemoteConnections", storages = @Storage("sparql-notebook-remote-connections.xml"))
public final class RemoteConnectionSettings implements PersistentStateComponent<RemoteConnectionSettings.State> {
    private State state = new State();

    @Override
    public synchronized @NotNull State getState() {
        return copy(state);
    }

    @Override
    public synchronized void loadState(@NotNull State state) {
        this.state = copy(state);
    }

    public synchronized List<RemoteConnection> getConnections() {
        List<RemoteConnection> connections = new ArrayList<>();
        if (state.connections == null) {
            return connections;
        }
        for (ConnectionState connection : state.connections) {
            if (connection != null) {
                connections.add(connection.toRemoteConnection());
            }
        }
        return List.copyOf(connections);
    }

    public synchronized void replaceAll(List<RemoteConnection> connections) {
        validateConnections(connections);
        State replacement = new State();
        for (RemoteConnection connection : connections) {
            replacement.connections.add(new ConnectionState(connection));
        }
        state = replacement;
    }

    public static void validateConnections(List<RemoteConnection> connections) {
        Set<String> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (RemoteConnection connection : connections) {
            if (!ids.add(connection.id())) {
                throw new IllegalArgumentException("Connection IDs must be unique");
            }
            if (!names.add(connection.name().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Connection names must be unique");
            }
        }
    }

    private static State copy(State source) {
        State result = new State();
        if (source != null && source.connections != null) {
            result.connections = new ArrayList<>();
            for (ConnectionState connection : source.connections) {
                result.connections.add(connection == null ? null : new ConnectionState(connection));
            }
        }
        return result;
    }

    public static final class State {
        public List<ConnectionState> connections = new ArrayList<>();
    }

    public static final class ConnectionState {
        public String id = "";
        public String name = "";
        public String queryEndpoint = "";
        public String updateEndpoint = "";
        public String username = "";

        public ConnectionState() {
        }

        private ConnectionState(RemoteConnection connection) {
            id = connection.id();
            name = connection.name();
            queryEndpoint = connection.queryEndpoint();
            updateEndpoint = connection.updateEndpoint();
            username = connection.username();
        }

        private ConnectionState(ConnectionState source) {
            id = source.id;
            name = source.name;
            queryEndpoint = source.queryEndpoint;
            updateEndpoint = source.updateEndpoint;
            username = source.username;
        }

        private RemoteConnection toRemoteConnection() {
            return new RemoteConnection(id, name, queryEndpoint, updateEndpoint, username);
        }
    }
}