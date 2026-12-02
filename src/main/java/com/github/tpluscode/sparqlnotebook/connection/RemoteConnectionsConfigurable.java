package com.github.tpluscode.sparqlnotebook.connection;

import com.github.tpluscode.sparqlnotebook.execution.RemoteSparqlClient;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Future;

public final class RemoteConnectionsConfigurable implements Configurable {
    private final RemoteConnectionSettings settings = ApplicationManager.getApplication()
            .getService(RemoteConnectionSettings.class);
    private final RemoteConnectionCredentials credentials = new RemoteConnectionCredentials();
    private final RemoteSparqlClient sparqlClient = new RemoteSparqlClient();
    private final DefaultListModel<ConnectionDraft> connectionsModel = new DefaultListModel<>();
    private final Map<String, char[]> pendingPasswords = new HashMap<>();
    private final Set<String> clearCredentialIds = new HashSet<>();

    private JPanel root;
    private JList<ConnectionDraft> connectionList;
    private JTextField nameField;
    private JTextField queryEndpointField;
    private JTextField updateEndpointField;
    private JTextField usernameField;
    private JPasswordField passwordField;
    private JCheckBox clearPasswordCheckBox;
    private JButton testConnectionButton;
    private JLabel testStatusLabel;
    private ConnectionDraft selectedDraft;
    private List<RemoteConnection> originalConnections = List.of();
    private Future<?> activeTest;
    private long testGeneration;
    private boolean loading;

    @Override
    public @Nls String getDisplayName() {
        return "SPARQL Notebook";
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (root == null) {
            root = new JPanel(new BorderLayout(12, 0));
            connectionList = new JList<>(connectionsModel);
            connectionList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            JPanel left = new JPanel(new BorderLayout(0, 8));
            left.setPreferredSize(new Dimension(220, 0));
            left.setBorder(BorderFactory.createTitledBorder("Connections"));
            left.add(new JScrollPane(connectionList), BorderLayout.CENTER);
            JButton addButton = new JButton("Add");
            JButton removeButton = new JButton("Remove");
            JPanel listButtons = new JPanel(new GridLayout(1, 2, 6, 0));
            listButtons.add(addButton);
            listButtons.add(removeButton);
            left.add(listButtons, BorderLayout.SOUTH);
            root.add(left, BorderLayout.WEST);
            root.add(createDetailsPanel(), BorderLayout.CENTER);

            connectionList.addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting() && !loading && root != null && connectionList != null) {
                    cancelActiveTest();
                    captureSelectedDraft();
                    selectedDraft = connectionList.getSelectedValue();
                    showSelectedDraft();
                }
            });
            addButton.addActionListener(event -> addConnection());
            removeButton.addActionListener(event -> removeSelectedConnection());
            testConnectionButton.addActionListener(event -> testSelectedConnection());
            loadSettings();
        }
        return root;
    }

    @Override
    public boolean isModified() {
        if (root == null) {
            return false;
        }
        captureSelectedDraft();
        try {
            return !currentConnections().equals(originalConnections)
                    || !pendingPasswords.isEmpty() || !clearCredentialIds.isEmpty();
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    @Override
    public void apply() throws ConfigurationException {
        captureSelectedDraft();
        List<RemoteConnection> connections;
        try {
            connections = currentConnections();
            RemoteConnectionSettings.validateConnections(connections);
        } catch (IllegalArgumentException e) {
            throw new ConfigurationException(e.getMessage());
        }

        Set<String> currentIds = new HashSet<>();
        for (RemoteConnection connection : connections) {
            currentIds.add(connection.id());
        }
        try {
            for (Map.Entry<String, char[]> entry : pendingPasswords.entrySet()) {
                if (currentIds.contains(entry.getKey())) {
                    credentials.setPassword(entry.getKey(), new String(entry.getValue()));
                }
            }
            for (String id : clearCredentialIds) {
                if (currentIds.contains(id)) {
                    credentials.clearPassword(id);
                }
            }
            for (RemoteConnection oldConnection : originalConnections) {
                if (!currentIds.contains(oldConnection.id())) {
                    credentials.clearPassword(oldConnection.id());
                }
            }
            settings.replaceAll(connections);
        } catch (RuntimeException e) {
            throw new ConfigurationException("Could not save remote connection settings or credentials: " + e.getMessage());
        }
        loadSettings();
    }

    @Override
    public void reset() {
        if (root != null) {
            loadSettings();
        }
    }

    @Override
    public void disposeUIResources() {
        loading = true;
        cancelActiveTest();
        clearPendingPasswords();
        connectionsModel.clear();
        selectedDraft = null;
        root = null;
        connectionList = null;
        nameField = null;
        queryEndpointField = null;
        updateEndpointField = null;
        usernameField = null;
        passwordField = null;
        clearPasswordCheckBox = null;
        testConnectionButton = null;
        testStatusLabel = null;
        loading = false;
    }

    private JPanel createDetailsPanel() {
        nameField = new JTextField();
        queryEndpointField = new JTextField();
        updateEndpointField = new JTextField();
        usernameField = new JTextField();
        passwordField = new JPasswordField();
        clearPasswordCheckBox = new JCheckBox("Remove saved password");
        testConnectionButton = new JButton("Test Connection");
        testStatusLabel = new JLabel(" ");

        JPanel details = new JPanel(new GridBagLayout());
        details.setBorder(BorderFactory.createTitledBorder("Remote connection"));
        addRow(details, 0, "Name", nameField);
        addRow(details, 1, "Query endpoint URL", queryEndpointField);
        addRow(details, 2, "Update endpoint URL (optional)", updateEndpointField);
        addRow(details, 3, "Username (optional)", usernameField);
        JPanel passwordPanel = new JPanel(new BorderLayout(6, 0));
        passwordPanel.add(passwordField, BorderLayout.CENTER);
        passwordPanel.add(clearPasswordCheckBox, BorderLayout.SOUTH);
        addRow(details, 4, "Password", passwordPanel);
        GridBagConstraints noteConstraints = new GridBagConstraints();
        noteConstraints.gridx = 0;
        noteConstraints.gridy = 5;
        noteConstraints.gridwidth = 2;
        noteConstraints.anchor = GridBagConstraints.LINE_START;
        noteConstraints.insets = new Insets(8, 8, 4, 8);
        details.add(new JLabel("<html>Passwords are stored securely. Leave blank to keep the saved password.</html>"),
                noteConstraints);
        JPanel testPanel = new JPanel(new BorderLayout(8, 0));
        testPanel.add(testConnectionButton, BorderLayout.WEST);
        testPanel.add(testStatusLabel, BorderLayout.CENTER);
        GridBagConstraints testConstraints = new GridBagConstraints();
        testConstraints.gridx = 0;
        testConstraints.gridy = 6;
        testConstraints.gridwidth = 2;
        testConstraints.anchor = GridBagConstraints.LINE_START;
        testConstraints.insets = new Insets(8, 8, 4, 8);
        details.add(testPanel, testConstraints);
        GridBagConstraints fillerConstraints = new GridBagConstraints();
        fillerConstraints.gridx = 0;
        fillerConstraints.gridy = 7;
        fillerConstraints.gridwidth = 2;
        fillerConstraints.weighty = 1;
        fillerConstraints.fill = GridBagConstraints.VERTICAL;
        details.add(new JPanel(), fillerConstraints);
        return details;
    }

    private static void addRow(JPanel panel, int row, String label, JComponent field) {
        GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = row;
        labelConstraints.anchor = GridBagConstraints.LINE_START;
        labelConstraints.insets = new Insets(6, 8, 6, 12);
        panel.add(new JLabel(label), labelConstraints);

        GridBagConstraints fieldConstraints = new GridBagConstraints();
        fieldConstraints.gridx = 1;
        fieldConstraints.gridy = row;
        fieldConstraints.weightx = 1;
        fieldConstraints.fill = GridBagConstraints.HORIZONTAL;
        fieldConstraints.insets = new Insets(6, 4, 6, 8);
        panel.add(field, fieldConstraints);
    }

    private void loadSettings() {
        cancelActiveTest();
        loading = true;
        clearPendingPasswords();
        originalConnections = settings.getConnections();
        connectionsModel.clear();
        for (RemoteConnection connection : originalConnections) {
            connectionsModel.addElement(new ConnectionDraft(connection));
        }
        if (!connectionsModel.isEmpty()) {
            connectionList.setSelectedIndex(0);
        } else {
            connectionList.clearSelection();
        }
        selectedDraft = connectionList.getSelectedValue();
        showSelectedDraft();
        loading = false;
    }

    private void addConnection() {
        cancelActiveTest();
        captureSelectedDraft();
        String name = "Remote connection";
        int suffix = 2;
        while (containsName(name)) {
            name = "Remote connection " + suffix++;
        }
        ConnectionDraft draft = new ConnectionDraft(UUID.randomUUID().toString(), name, "", "", "");
        loading = true;
        connectionsModel.addElement(draft);
        connectionList.setSelectedIndex(connectionsModel.size() - 1);
        selectedDraft = draft;
        loading = false;
        showSelectedDraft();
    }

    private void removeSelectedConnection() {
        cancelActiveTest();
        captureSelectedDraft();
        int selectedIndex = connectionList.getSelectedIndex();
        if (selectedIndex < 0) {
            return;
        }
        ConnectionDraft removed = connectionsModel.getElementAt(selectedIndex);
        discardPendingPassword(removed.id);
        clearCredentialIds.remove(removed.id);
        loading = true;
        connectionsModel.remove(selectedIndex);
        if (!connectionsModel.isEmpty()) {
            connectionList.setSelectedIndex(Math.min(selectedIndex, connectionsModel.size() - 1));
        }
        selectedDraft = connectionList.getSelectedValue();
        loading = false;
        showSelectedDraft();
    }

    private void captureSelectedDraft() {
        if (selectedDraft == null || root == null) {
            return;
        }
        selectedDraft.name = nameField.getText();
        selectedDraft.queryEndpoint = queryEndpointField.getText();
        selectedDraft.updateEndpoint = updateEndpointField.getText();
        selectedDraft.username = usernameField.getText();
        char[] password = passwordField.getPassword();
        if (password.length > 0) {
            discardPendingPassword(selectedDraft.id);
            pendingPasswords.put(selectedDraft.id, password);
            clearCredentialIds.remove(selectedDraft.id);
        } else {
            Arrays.fill(password, '\0');
            if (clearPasswordCheckBox.isSelected()) {
                clearCredentialIds.add(selectedDraft.id);
            } else {
                clearCredentialIds.remove(selectedDraft.id);
            }
            discardPendingPassword(selectedDraft.id);
        }
        connectionList.repaint();
    }

    private void showSelectedDraft() {
        boolean hasSelection = selectedDraft != null;
        boolean fieldsEnabled = hasSelection && activeTest == null;
        nameField.setEnabled(fieldsEnabled);
        queryEndpointField.setEnabled(fieldsEnabled);
        updateEndpointField.setEnabled(fieldsEnabled);
        usernameField.setEnabled(fieldsEnabled);
        passwordField.setEnabled(fieldsEnabled);
        clearPasswordCheckBox.setEnabled(fieldsEnabled);
        testConnectionButton.setEnabled(fieldsEnabled);
        testStatusLabel.setText(" ");
        if (!hasSelection) {
            nameField.setText("");
            queryEndpointField.setText("");
            updateEndpointField.setText("");
            usernameField.setText("");
            passwordField.setText("");
            clearPasswordCheckBox.setSelected(false);
            return;
        }
        nameField.setText(selectedDraft.name);
        queryEndpointField.setText(selectedDraft.queryEndpoint);
        updateEndpointField.setText(selectedDraft.updateEndpoint);
        usernameField.setText(selectedDraft.username);
        char[] pending = pendingPasswords.get(selectedDraft.id);
        passwordField.setText(pending == null ? "" : new String(pending));
        clearPasswordCheckBox.setSelected(clearCredentialIds.contains(selectedDraft.id));
    }

    private void testSelectedConnection() {
        captureSelectedDraft();
        ConnectionDraft draft = selectedDraft;
        if (draft == null) {
            return;
        }

        RemoteConnection connection;
        try {
            connection = new RemoteConnection(draft.id, draft.name, draft.queryEndpoint,
                    draft.updateEndpoint, draft.username);
        } catch (IllegalArgumentException e) {
            testStatusLabel.setText(e.getMessage());
            return;
        }

        char[] pendingPassword = pendingPasswords.get(draft.id);
        char[] passwordSnapshot = pendingPassword == null ? null : pendingPassword.clone();
        boolean useSavedPassword = passwordSnapshot == null && !clearCredentialIds.contains(draft.id);
        String connectionId = draft.id;
        cancelActiveTest();
        long requestGeneration = ++testGeneration;
        testConnectionButton.setEnabled(false);
        testStatusLabel.setText("Testing query endpoint with ASK {}…");
        setConnectionFieldsEnabled(false);
        activeTest = ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                String password = passwordSnapshot == null
                        ? (useSavedPassword ? credentials.getPassword(connectionId) : null)
                        : new String(passwordSnapshot);
                boolean result = sparqlClient.testConnection(connection, password);
                String message = result
                        ? "Connection successful (ASK returned true)."
                        : "Connection successful (ASK returned false).";
                finishConnectionTest(requestGeneration, connectionId, message);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                finishConnectionTest(requestGeneration, connectionId, "Connection test canceled.");
            } catch (IOException e) {
                finishConnectionTest(requestGeneration, connectionId, "Connection test failed: " + e.getMessage());
            } catch (RuntimeException e) {
                finishConnectionTest(requestGeneration, connectionId,
                        "Connection test failed; check the IDE credential store and connection settings.");
            } finally {
                if (passwordSnapshot != null) {
                    Arrays.fill(passwordSnapshot, '\0');
                }
            }
        });
    }

    private void finishConnectionTest(long requestGeneration, String connectionId, String message) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (root == null || requestGeneration != testGeneration || selectedDraft == null
                    || !selectedDraft.id.equals(connectionId)) {
                return;
            }
            activeTest = null;
            setConnectionFieldsEnabled(true);
            testConnectionButton.setEnabled(true);
            testStatusLabel.setText(message);
        });
    }

    private void cancelActiveTest() {
        testGeneration++;
        if (activeTest != null) {
            activeTest.cancel(true);
            activeTest = null;
        }
        if (testConnectionButton != null) {
            boolean hasSelection = selectedDraft != null;
            testConnectionButton.setEnabled(hasSelection);
            setConnectionFieldsEnabled(hasSelection);
        }
    }

    private void setConnectionFieldsEnabled(boolean enabled) {
        if (nameField == null) {
            return;
        }
        nameField.setEnabled(enabled);
        queryEndpointField.setEnabled(enabled);
        updateEndpointField.setEnabled(enabled);
        usernameField.setEnabled(enabled);
        passwordField.setEnabled(enabled);
        clearPasswordCheckBox.setEnabled(enabled);
    }

    private List<RemoteConnection> currentConnections() {
        List<RemoteConnection> connections = new ArrayList<>();
        for (int i = 0; i < connectionsModel.size(); i++) {
            ConnectionDraft draft = connectionsModel.getElementAt(i);
            connections.add(new RemoteConnection(draft.id, draft.name, draft.queryEndpoint,
                    draft.updateEndpoint, draft.username));
        }
        return List.copyOf(connections);
    }

    private boolean containsName(String name) {
        for (int i = 0; i < connectionsModel.size(); i++) {
            if (connectionsModel.getElementAt(i).name.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private void discardPendingPassword(String id) {
        char[] previous = pendingPasswords.remove(id);
        if (previous != null) {
            Arrays.fill(previous, '\0');
        }
    }

    private void clearPendingPasswords() {
        pendingPasswords.values().forEach(password -> Arrays.fill(password, '\0'));
        pendingPasswords.clear();
        clearCredentialIds.clear();
    }

    private static final class ConnectionDraft {
        private final String id;
        private String name;
        private String queryEndpoint;
        private String updateEndpoint;
        private String username;

        private ConnectionDraft(RemoteConnection connection) {
            this(connection.id(), connection.name(), connection.queryEndpoint(),
                    connection.updateEndpoint(), connection.username());
        }

        private ConnectionDraft(String id, String name, String queryEndpoint, String updateEndpoint, String username) {
            this.id = id;
            this.name = name;
            this.queryEndpoint = queryEndpoint;
            this.updateEndpoint = updateEndpoint;
            this.username = username;
        }

        @Override
        public String toString() {
            return name.isBlank() ? "Unnamed connection" : name;
        }
    }
}