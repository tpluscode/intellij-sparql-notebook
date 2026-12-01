package com.github.tpluscode.sparqlnotebook.connection;

import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

public record RemoteConnection(String id, String name, String queryEndpoint, String updateEndpoint, String username) {
    public RemoteConnection {
        id = requireText(id, "Connection ID");
        name = requireText(name, "Connection name");
        queryEndpoint = validateEndpoint(queryEndpoint, false, "Query endpoint");
        updateEndpoint = validateEndpoint(updateEndpoint, true, "Update endpoint");
        username = username == null ? "" : username.trim();
    }

    public static RemoteConnection create(String name, String queryEndpoint, String updateEndpoint, String username) {
        return new RemoteConnection(UUID.randomUUID().toString(), name, queryEndpoint, updateEndpoint, username);
    }

    public static String validateEndpoint(String value, boolean optional, String label) {
        String endpoint = value == null ? "" : value.trim();
        if (endpoint.isEmpty() && optional) {
            return "";
        }
        if (endpoint.isEmpty()) {
            throw new IllegalArgumentException(label + " is required");
        }

        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(label + " must be a valid absolute HTTP(S) URL", e);
        }
        String scheme = uri.getScheme();
        if (!uri.isAbsolute() || scheme == null
                || !(scheme.toLowerCase(Locale.ROOT).equals("http") || scheme.toLowerCase(Locale.ROOT).equals("https"))
                || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException(label + " must be an HTTP(S) URL without embedded credentials or a fragment");
        }
        return endpoint;
    }

    private static String requireText(String value, String label) {
        String text = Objects.requireNonNullElse(value, "").trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(label + " is required");
        }
        return text;
    }
}