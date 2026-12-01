package com.github.tpluscode.sparqlnotebook.connection;

import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.Credentials;
import com.intellij.ide.passwordSafe.PasswordSafe;

import java.util.Objects;

public final class RemoteConnectionCredentials {
    private static final String SERVICE_PREFIX = "com.github.tpluscode.sparql-notebook.remote-connection:";

    public void setPassword(String connectionId, String password) {
        Credentials credentials = password == null ? null : new Credentials("", password);
        PasswordSafe.getInstance().set(attributes(connectionId), credentials);
    }

    public void clearPassword(String connectionId) {
        setPassword(connectionId, null);
    }

    public static String serviceNameFor(String connectionId) {
        return SERVICE_PREFIX + Objects.requireNonNull(connectionId, "connectionId");
    }

    private static CredentialAttributes attributes(String connectionId) {
        return new CredentialAttributes(serviceNameFor(connectionId));
    }
}