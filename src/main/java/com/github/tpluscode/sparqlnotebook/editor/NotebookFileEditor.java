package com.github.tpluscode.sparqlnotebook.editor;

import com.github.tpluscode.sparqlnotebook.connection.RemoteConnection;
import com.github.tpluscode.sparqlnotebook.connection.RemoteConnectionCredentials;
import com.github.tpluscode.sparqlnotebook.connection.RemoteConnectionSettings;
import com.github.tpluscode.sparqlnotebook.execution.CellEndpointResolver;
import com.github.tpluscode.sparqlnotebook.execution.RemoteSparqlClient;
import com.github.tpluscode.sparqlnotebook.execution.SparqlOperationClassifier;
import com.github.tpluscode.sparqlnotebook.notebook.LinkedQueryFiles;
import com.github.tpluscode.sparqlnotebook.notebook.MarkdownExporter;
import com.github.tpluscode.sparqlnotebook.notebook.Notebook;
import com.github.tpluscode.sparqlnotebook.notebook.NotebookCell;
import com.github.tpluscode.sparqlnotebook.notebook.NotebookFormatException;
import com.github.tpluscode.sparqlnotebook.notebook.NotebookSerializer;
import com.intellij.diff.DiffManager;
import com.intellij.diff.DiffRequestFactory;
import com.intellij.diff.merge.MergeResult;
import com.intellij.diff.merge.TextMergeRequest;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorState;
import com.intellij.openapi.fileEditor.FileEditorStateLevel;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

public final class NotebookFileEditor extends UserDataHolderBase implements FileEditor {
    private static final String MODIFIED_PROPERTY = "modified";

    private final Project project;
    private final VirtualFile file;
    private final Document document;
    private final NotebookSerializer serializer = new NotebookSerializer();
    private final LinkedQueryFiles linkedQueryFiles = new LinkedQueryFiles();
    private final RemoteConnectionSettings connectionSettings = ApplicationManager.getApplication()
            .getService(RemoteConnectionSettings.class);
    private final RemoteConnectionCredentials connectionCredentials = new RemoteConnectionCredentials();
    private final CellEndpointResolver endpointResolver = new CellEndpointResolver();
    private final RemoteSparqlClient sparqlClient = new RemoteSparqlClient();
    private final Map<Path, Document> linkedDocuments = new LinkedHashMap<>();
    private final Map<Document, DocumentListener> linkedDocumentListeners = new IdentityHashMap<>();
    private final Set<Document> synchronizingDocuments = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Path> activeMerges = new HashSet<>();
    private final Map<NotebookCell, CellExecutionView> executionViews = new IdentityHashMap<>();
    private final PropertyChangeSupport propertyChanges = new PropertyChangeSupport(this);
    private final JPanel component = new JPanel(new BorderLayout());
    private final JPanel cellList = new JPanel();
    private final JLabel message = new JLabel(" ");
    private Notebook notebook;
    private JComboBox<RemoteConnection> connectionSelector;
    private RemoteConnection selectedConnection;
    private boolean loadingConnections;
    private boolean updatingDocument;
    private volatile boolean disposed;
    private final AtomicLong externalChangeVersion = new AtomicLong();

    private final DocumentListener documentListener = new DocumentListener() {
        @Override
        public void documentChanged(@NotNull DocumentEvent event) {
            if (!updatingDocument) {
                externalChangeVersion.incrementAndGet();
                readDocument();
            }
        }
    };

    NotebookFileEditor(Project project, VirtualFile file) {
        this.project = project;
        this.file = file;
        document = Objects.requireNonNull(FileDocumentManager.getInstance().getDocument(file));
        document.addDocumentListener(documentListener);
        initialize();
    }

    private void initialize() {
        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.add(button("Add Markdown cell", () -> addCell(NotebookCell.markdown(""))));
        toolbar.add(button("Add SPARQL cell", () -> addCell(NotebookCell.sparql(""))));
        toolbar.add(button("Export Markdown", this::exportMarkdown));
        toolbar.addSeparator();
        toolbar.add(new JLabel("Connection:"));
        connectionSelector = new JComboBox<>();
        connectionSelector.setRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                setText(value instanceof RemoteConnection connection ? connection.name() : "Select connection");
                return this;
            }
        });
        connectionSelector.addActionListener(event -> {
            if (!loadingConnections) {
                RemoteConnection connection = (RemoteConnection) connectionSelector.getSelectedItem();
                if (!Objects.equals(selectedConnection, connection)) {
                    selectedConnection = connection;
                    cancelRunningExecutions("Connection selection changed. Run the cell again.");
                }
            }
        });
        toolbar.add(connectionSelector);
        toolbar.add(button("Refresh connections", this::reloadConnections));
        reloadConnections();

        cellList.setLayout(new BoxLayout(cellList, BoxLayout.Y_AXIS));
        message.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        component.add(toolbar, BorderLayout.NORTH);
        component.add(new JScrollPane(cellList), BorderLayout.CENTER);
        component.add(message, BorderLayout.SOUTH);
        component.setPreferredSize(new Dimension(700, 500));

        try {
            notebook = deserializeDocument();
            linkedQueryFiles.load(notebook, file.toNioPath());
            refreshLinkedDocumentListeners();
            rebuildCells();
            ApplicationManager.getApplication().invokeLater(
                    this::synchronizeNotebookChanges, ModalityState.defaultModalityState());
        } catch (NotebookFormatException e) {
            notebook = null;
            showError("Cannot open notebook: " + e.getMessage());
        } catch (IOException e) {
            showError("Could not load a linked query file: " + e.getMessage());
            if (notebook == null) {
                try {
                    notebook = deserializeDocument();
                    rebuildCells();
                } catch (NotebookFormatException formatException) {
                    showError("Cannot open notebook: " + formatException.getMessage());
                }
            } else {
                rebuildCells();
            }
        }
    }

    private JButton button(String title, Runnable action) {
        JButton button = new JButton(title);
        button.addActionListener(event -> action.run());
        return button;
    }

    private void reloadConnections() {
        if (connectionSelector == null) {
            return;
        }
        RemoteConnection previousSelection = selectedConnection;
        String previousId = previousSelection == null ? null : previousSelection.id();
        RemoteConnection restoredSelection = null;
        loadingConnections = true;
        try {
            connectionSelector.removeAllItems();
            connectionSelector.addItem(null);
            for (RemoteConnection connection : connectionSettings.getConnections()) {
                connectionSelector.addItem(connection);
                if (connection.id().equals(previousId)) {
                    restoredSelection = connection;
                }
            }
            connectionSelector.setSelectedItem(restoredSelection);
            selectedConnection = restoredSelection;
        } finally {
            loadingConnections = false;
        }
        if (!Objects.equals(previousSelection, restoredSelection)) {
            cancelRunningExecutions("Connection configuration changed. Run the cell again.");
        }
    }

    private void executeCell(NotebookCell cell, CellExecutionView view) {
        if (disposed || project.isDisposed() || notebook == null || !notebook.cells().contains(cell)) {
            return;
        }
        if (view.request != null) {
            view.request.cancel(true);
        }
        long requestGeneration = ++view.generation;
        String sparql = cell.value();
        RemoteConnection connection = selectedConnection;
        view.output.setText("Running…");
        view.output.setForeground(java.awt.Color.GRAY);
        view.outputPane.setVisible(true);
        view.outputPane.revalidate();
        view.runButton.setEnabled(false);
        view.request = ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                CellEndpointResolver.Resolution resolution = endpointResolver.resolve(sparql, connection);
                String password = resolution.useConnectionCredentials() && connection != null
                        ? connectionCredentials.getPassword(connection.id())
                        : null;
                RemoteSparqlClient.Result result = sparqlClient.execute(resolution, connection, sparql, password);
                finishCellExecution(cell, view, requestGeneration, result, null);
            } catch (IllegalArgumentException e) {
                finishCellExecution(cell, view, requestGeneration, null, e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                finishCellExecution(cell, view, requestGeneration, null, "Execution canceled.");
            } catch (IOException e) {
                finishCellExecution(cell, view, requestGeneration, null, e.getMessage());
            } catch (RuntimeException e) {
                finishCellExecution(cell, view, requestGeneration, null, "SPARQL execution failed.");
            }
        });
    }

    private void finishCellExecution(NotebookCell cell, CellExecutionView view, long requestGeneration,
                                     RemoteSparqlClient.Result result, String failure) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || project.isDisposed() || notebook == null || executionViews.get(cell) != view
                    || view.generation != requestGeneration || !notebook.cells().contains(cell)) {
                return;
            }
            view.request = null;
            view.runButton.setEnabled(true);
            if (failure != null) {
                view.output.setText("Execution failed: " + failure);
                view.output.setForeground(java.awt.Color.RED.darker());
            } else {
                String output = result.body();
                if (result.operation() == SparqlOperationClassifier.Operation.UPDATE
                        && output.isBlank()) {
                    output = "Update completed successfully.";
                } else if (!result.contentType().isBlank()) {
                    output = result.contentType() + "\n\n" + output;
                }
                view.output.setText(output);
                view.output.setForeground(null);
            }
            view.output.setCaretPosition(0);
            view.outputPane.setVisible(true);
            view.outputPane.revalidate();
            view.outputPane.repaint();
        }, ModalityState.defaultModalityState());
    }

    private void invalidateCellExecution(NotebookCell cell) {
        CellExecutionView view = executionViews.get(cell);
        if (view == null) {
            return;
        }
        view.generation++;
        if (view.request != null) {
            view.request.cancel(true);
            view.request = null;
            view.runButton.setEnabled(true);
        }
        if (view.outputPane.isVisible()) {
            view.output.setText("SPARQL changed. Run the cell again to refresh results.");
            view.output.setForeground(java.awt.Color.GRAY);
        }
    }

    private void cancelRunningExecutions(String status) {
        for (CellExecutionView view : executionViews.values()) {
            if (view.request == null) {
                continue;
            }
            view.generation++;
            view.request.cancel(true);
            view.request = null;
            view.runButton.setEnabled(true);
            view.output.setText(status);
            view.output.setForeground(java.awt.Color.GRAY);
            view.outputPane.setVisible(true);
        }
    }

    private void cancelAllCellExecutions() {
        for (CellExecutionView view : executionViews.values()) {
            view.generation++;
            if (view.request != null) {
                view.request.cancel(true);
                view.request = null;
            }
        }
    }

    private Notebook deserializeDocument() {
        String text = document.getText();
        return text.isEmpty() ? Notebook.empty() : serializer.deserialize(text);
    }

    private void readDocument() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::readDocument);
            return;
        }
        try {
            notebook = deserializeDocument();
            clearMessage();
            refreshLinkedDocumentListeners();
            rebuildCells();
            ApplicationManager.getApplication().invokeLater(
                    this::synchronizeNotebookChanges, ModalityState.defaultModalityState());
        } catch (NotebookFormatException e) {
            notebook = null;
            refreshLinkedDocumentListeners();
            rebuildCells();
            showError("Notebook JSON is currently invalid: " + e.getMessage());
        }
    }

    private void rebuildCells() {
        cancelAllCellExecutions();
        cellList.removeAll();
        executionViews.clear();
        if (notebook != null) {
            for (int index = 0; index < notebook.cells().size(); index++) {
                int cellIndex = index;
                NotebookCell cell = notebook.cells().get(index);
                cellList.add(createCellPanel(cell, cellIndex));
                cellList.add(Box.createVerticalStrut(8));
            }
        }
        cellList.revalidate();
        cellList.repaint();
    }

    private JPanel createCellPanel(NotebookCell cell, int index) {
        JPanel panel = new JPanel(new BorderLayout(4, 4));
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEtchedBorder(), BorderFactory.createEmptyBorder(6, 6, 6, 6)));

        JPanel header = new JPanel(new BorderLayout());
        header.add(new JLabel(cell.kind() == NotebookCell.MARKDOWN ? "Markdown" : "SPARQL"), BorderLayout.WEST);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        CellExecutionView executionView = cell.kind() == NotebookCell.CODE ? new CellExecutionView() : null;
        if (cell.kind() == NotebookCell.CODE) {
            executionViews.put(cell, executionView);
            JButton runButton = button("Run", () -> executeCell(cell, executionView));
            executionView.runButton = runButton;
            controls.add(runButton);
            controls.add(button(cell.linkedFile() == null ? "Link query" : "Change link", () -> linkCell(cell)));
            if (cell.linkedFile() != null) {
                controls.add(button("Unlink", () -> unlinkCell(cell)));
            }
        }
        controls.add(button("↑", () -> moveCell(index, index - 1)));
        controls.add(button("↓", () -> moveCell(index, index + 1)));
        controls.add(button("Remove", () -> removeCell(index)));
        header.add(controls, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);

        JTextArea textArea = new JTextArea(cell.value(), 6, 80);
        textArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, textArea.getFont().getSize()));
        textArea.setLineWrap(cell.kind() == NotebookCell.MARKDOWN);
        textArea.setWrapStyleWord(true);
        textArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent event) {
                updateCell(cell, textArea.getText());
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent event) {
                updateCell(cell, textArea.getText());
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent event) {
                updateCell(cell, textArea.getText());
            }
        });
        JScrollPane scrollPane = new JScrollPane(textArea);
        if (cell.kind() == NotebookCell.CODE) {
            TransferHandler transferHandler = queryFileTransferHandler(cell);
            panel.setTransferHandler(transferHandler);
            textArea.setTransferHandler(transferHandler);
            scrollPane.setTransferHandler(transferHandler);
        }
        panel.add(scrollPane, BorderLayout.CENTER);
        if (executionView != null) {
            panel.add(executionView.outputPane, BorderLayout.SOUTH);
        }
        return panel;
    }

    private void updateCell(NotebookCell cell, String value) {
        if (notebook == null || updatingDocument || value.equals(cell.value())) {
            return;
        }
        invalidateCellExecution(cell);
        boolean wasModified = isModified();
        cell.setValue(value);
        writeNotebookDocument(this::synchronizeNotebookChanges);
        fireModifiedChange(wasModified);
    }

    private void refreshLinkedDocumentListeners() {
        Map<Path, Document> activeDocuments = new LinkedHashMap<>();
        if (notebook != null) {
            for (NotebookCell cell : notebook.cells()) {
                if (cell.linkedFile() == null) {
                    continue;
                }
                try {
                    Path queryPath = linkedQueryPath(cell);
                    VirtualFile queryFile = LocalFileSystem.getInstance().findFileByNioFile(queryPath);
                    Document queryDocument = queryFile == null || !queryFile.isValid()
                            ? null
                            : ReadAction.compute(() -> FileDocumentManager.getInstance().getDocument(queryFile));
                    if (queryDocument == null) {
                        showError("Linked query file is unavailable: " + queryPath);
                        continue;
                    }
                    activeDocuments.put(queryPath, queryDocument);
                } catch (IOException e) {
                    showError("Could not resolve a linked query file: " + e.getMessage());
                }
            }
        }

        Set<Document> activeDocumentsSet = Collections.newSetFromMap(new IdentityHashMap<>());
        activeDocumentsSet.addAll(activeDocuments.values());
        linkedDocumentListeners.entrySet().removeIf(entry -> {
            if (activeDocumentsSet.contains(entry.getKey())) {
                return false;
            }
            entry.getKey().removeDocumentListener(entry.getValue());
            return true;
        });
        linkedDocuments.clear();
        linkedDocuments.putAll(activeDocuments);
        for (Document queryDocument : activeDocuments.values()) {
            linkedDocumentListeners.computeIfAbsent(queryDocument, document -> {
                DocumentListener listener = new DocumentListener() {
                    @Override
                    public void documentChanged(@NotNull DocumentEvent event) {
                        if (!disposed && !synchronizingDocuments.contains(document)) {
                            ApplicationManager.getApplication().invokeLater(
                                    NotebookFileEditor.this::synchronizeNotebookChanges,
                                    ModalityState.defaultModalityState());
                        }
                    }
                };
                document.addDocumentListener(listener);
                return listener;
            });
        }
    }

    private void synchronizeNotebookChanges() {
        if (disposed || project.isDisposed() || notebook == null) {
            return;
        }
        for (Map.Entry<Path, Document> entry : new ArrayList<>(linkedDocuments.entrySet())) {
            synchronizeLinkedPath(entry.getKey(), entry.getValue());
        }
    }

    void synchronizeAfterDocumentSave(Document savedDocument) {
        if (savedDocument == document || linkedDocumentListeners.containsKey(savedDocument)) {
            ApplicationManager.getApplication().invokeLater(
                    this::synchronizeNotebookChanges, ModalityState.defaultModalityState());
        }
    }

    private void synchronizeLinkedPath(Path queryPath, Document queryDocument) {
        if (disposed || notebook == null || activeMerges.contains(queryPath)) {
            return;
        }
        VirtualFile queryFile = FileDocumentManager.getInstance().getFile(queryDocument);
        if (queryFile == null || !queryFile.isValid()) {
            linkedQueryFiles.markConflict(queryPath);
            showError("Linked query file is no longer available: " + queryPath);
            return;
        }
        List<NotebookCell> cells = linkedCells(queryPath);
        if (cells.isEmpty()) {
            return;
        }
        String notebookContents = cells.get(0).value();
        if (cells.stream().anyMatch(cell -> !cell.value().equals(notebookContents))) {
            linkedQueryFiles.markConflict(queryPath);
            showError("Multiple notebook cells link to " + queryPath
                    + " with different contents. Make the linked cells identical before synchronizing.");
            return;
        }

        String queryContents = queryDocument.getText();
        LinkedQueryFiles.SyncAction action;
        try {
            action = linkedQueryFiles.decide(cells.get(0), file.toNioPath(), queryContents);
        } catch (IOException e) {
            linkedQueryFiles.markConflict(queryPath);
            showError("Could not synchronize linked query file: " + e.getMessage());
            return;
        }

        switch (action) {
            case UNCHANGED -> linkedQueryFiles.markSynchronized(queryPath, queryContents);
            case NOTEBOOK_TO_QUERY -> {
                if (setDocumentText(queryDocument, notebookContents)) {
                    linkedQueryFiles.markSynchronized(queryPath, notebookContents);
                    clearMessage();
                } else {
                    linkedQueryFiles.markConflict(queryPath);
                }
            }
            case QUERY_TO_NOTEBOOK -> {
                cells.forEach(cell -> cell.setValue(queryContents));
                linkedQueryFiles.markConflict(queryPath);
                activeMerges.add(queryPath);
                rebuildCells();
                writeNotebookDocument(
                        () -> {
                            if (!queryDocument.getText().equals(queryContents)) {
                                linkedQueryFiles.markConflict(queryPath);
                                activeMerges.remove(queryPath);
                                ApplicationManager.getApplication().invokeLater(
                                        this::synchronizeNotebookChanges, ModalityState.defaultModalityState());
                                return;
                            }
                            linkedQueryFiles.markSynchronized(queryPath, queryContents);
                            activeMerges.remove(queryPath);
                            clearMessage();
                        },
                        () -> activeMerges.remove(queryPath));
            }
            case MERGE -> showLinkedQueryMerge(queryPath, queryDocument, cells, notebookContents, queryContents);
        }
    }

    private void showLinkedQueryMerge(Path queryPath, Document queryDocument, List<NotebookCell> cells,
                                      String notebookContents, String queryContents) {
        VirtualFile queryFile = FileDocumentManager.getInstance().getFile(queryDocument);
        if (queryFile == null || !queryFile.isValid()) {
            linkedQueryFiles.markConflict(queryPath);
            showError("Linked query file is no longer available: " + queryPath);
            return;
        }
        if (!queryFile.isWritable()) {
            linkedQueryFiles.markConflict(queryPath);
            showError("Linked query file is read-only: " + queryPath);
            return;
        }

        linkedQueryFiles.markConflict(queryPath);
        activeMerges.add(queryPath);
        String baseline = linkedQueryFiles.synchronizedContents(queryPath);
        if (baseline == null) {
            baseline = "";
        }
        try {
            TextMergeRequest[] requestHolder = new TextMergeRequest[1];
            TextMergeRequest request = DiffRequestFactory.getInstance().createTextMergeRequest(
                    project,
                    queryFile,
                    List.of(notebookContents.getBytes(StandardCharsets.UTF_8),
                            baseline.getBytes(StandardCharsets.UTF_8), queryContents.getBytes(StandardCharsets.UTF_8)),
                    "Resolve linked SPARQL query changes",
                    List.of("Notebook cell", "Last synchronized", queryFile.getName()),
                    result -> {
                        try {
                            if (result == MergeResult.CANCEL) {
                                linkedQueryFiles.markConflict(queryPath);
                                showError("Linked query conflict remains unresolved: " + queryPath);
                                activeMerges.remove(queryPath);
                                return;
                            }
                            String mergedContents = requestHolder[0].getOutputContent().getDocument().getText();
                            String currentQueryContents = queryDocument.getText();
                            if ((!currentQueryContents.equals(queryContents)
                                    && !currentQueryContents.equals(mergedContents))
                                    || cells.stream().anyMatch(cell -> !cell.value().equals(notebookContents))) {
                                linkedQueryFiles.markConflict(queryPath);
                                showError("A linked document changed while the merge was open; both versions were left intact.");
                                activeMerges.remove(queryPath);
                                return;
                            }
                            if (!currentQueryContents.equals(mergedContents)
                                    && !setDocumentText(queryDocument, mergedContents)) {
                                linkedQueryFiles.markConflict(queryPath);
                                activeMerges.remove(queryPath);
                                return;
                            }
                            cells.forEach(cell -> cell.setValue(mergedContents));
                            rebuildCells();
                            writeNotebookDocument(
                                    () -> {
                                        if (!queryDocument.getText().equals(mergedContents)) {
                                            linkedQueryFiles.markConflict(queryPath);
                                            activeMerges.remove(queryPath);
                                            ApplicationManager.getApplication().invokeLater(
                                                    this::synchronizeNotebookChanges,
                                                    ModalityState.defaultModalityState());
                                            return;
                                        }
                                        linkedQueryFiles.markSynchronized(queryPath, mergedContents);
                                        activeMerges.remove(queryPath);
                                        clearMessage();
                                    },
                                    () -> activeMerges.remove(queryPath));
                        } catch (RuntimeException e) {
                            activeMerges.remove(queryPath);
                            linkedQueryFiles.markConflict(queryPath);
                            showError("Could not apply linked query merge: " + e.getMessage());
                        }
                    });
            requestHolder[0] = request;
            DiffManager.getInstance().showMerge(project, request);
        } catch (Exception e) {
            activeMerges.remove(queryPath);
            linkedQueryFiles.markConflict(queryPath);
            showError("Could not open the linked query merge dialog: " + e.getMessage());
        }
    }

    private boolean setDocumentText(Document target, String contents) {
        if (target.getText().equals(contents)) {
            return true;
        }
        VirtualFile targetFile = FileDocumentManager.getInstance().getFile(target);
        if (targetFile == null || !targetFile.isValid() || !targetFile.isWritable()) {
            showError("Cannot update the linked query document because its file is unavailable or read-only.");
            return false;
        }
        boolean wasModified = target == document && isModified();
        synchronizingDocuments.add(target);
        try {
            WriteCommandAction.runWriteCommandAction(project, () -> target.setText(contents));
            if (target == document) {
                fireModifiedChange(wasModified);
            }
            return true;
        } catch (RuntimeException e) {
            showError("Could not update a linked document: " + e.getMessage());
            return false;
        } finally {
            synchronizingDocuments.remove(target);
        }
    }

    private List<NotebookCell> linkedCells(Path queryPath) {
        if (notebook == null) {
            return List.of();
        }
        List<NotebookCell> cells = new ArrayList<>();
        for (NotebookCell cell : notebook.cells()) {
            if (cell.linkedFile() == null) {
                continue;
            }
            try {
                if (linkedQueryPath(cell).equals(queryPath)) {
                    cells.add(cell);
                }
            } catch (IOException e) {
                showError("Could not resolve a linked query file: " + e.getMessage());
            }
        }
        return cells;
    }

    private Path linkedQueryPath(NotebookCell cell) throws IOException {
        Path linkedPath = Path.of(cell.linkedFile());
        Path resolved = linkedPath.isAbsolute() ? linkedPath : file.toNioPath().getParent().resolve(linkedPath);
        return resolved.toAbsolutePath().normalize();
    }

    private void linkCell(NotebookCell cell) {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, false, false, false, false, false)
                .withTitle("Link Query File")
                .withDescription("Select an existing .sparql or .rq file")
                .withFileFilter(candidate -> candidate.isDirectory()
                        || isQueryFile(candidate.getName()));
        VirtualFile selectedFile = FileChooser.chooseFile(descriptor, project, file.getParent());
        if (selectedFile == null) {
            return;
        }
        linkCell(cell, selectedFile);
    }

    private TransferHandler queryFileTransferHandler(NotebookCell cell) {
        return new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                        || support.getComponent() instanceof JTextArea
                        && support.isDataFlavorSupported(DataFlavor.stringFlavor);
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) {
                    return false;
                }
                try {
                    if (support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        Object transferData = support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                        if (!(transferData instanceof List<?> files) || files.size() != 1
                                || !(files.get(0) instanceof File droppedFile)) {
                            return false;
                        }
                        VirtualFile queryFile = LocalFileSystem.getInstance()
                                .refreshAndFindFileByNioFile(droppedFile.toPath().toAbsolutePath().normalize());
                        if (queryFile == null) {
                            showError("Could not find the dropped query file in the IDE: " + droppedFile);
                            return false;
                        }
                        linkCell(cell, queryFile);
                        return true;
                    }
                    JTextArea textArea = (JTextArea) support.getComponent();
                    String text = (String) support.getTransferable().getTransferData(DataFlavor.stringFlavor);
                    textArea.replaceSelection(text);
                    return true;
                } catch (UnsupportedFlavorException | IOException e) {
                    showError("Could not import dropped content: " + e.getMessage());
                    return false;
                }
            }

            @Override
            protected Transferable createTransferable(JComponent component) {
                if (component instanceof JTextArea textArea && textArea.getSelectedText() != null) {
                    return new StringSelection(textArea.getSelectedText());
                }
                return null;
            }

            @Override
            public int getSourceActions(JComponent component) {
                return component instanceof JTextArea ? COPY_OR_MOVE : NONE;
            }

            @Override
            protected void exportDone(JComponent component, Transferable transferable, int action) {
                if (action == MOVE && component instanceof JTextArea textArea) {
                    textArea.replaceSelection("");
                }
            }
        };
    }

    private void linkCell(NotebookCell cell, VirtualFile queryFile) {
        if (!cell.value().isEmpty() && Messages.showYesNoDialog(project,
                "Linking replaces the cell text with the query file contents. Continue?",
                "Link Query File", null) != Messages.YES) {
            return;
        }
        try {
            boolean wasModified = isModified();
            String linkedPath = LinkedQueryFiles.referenceFor(file.toNioPath(), queryFile.toNioPath());
            Document queryDocument = ReadAction.compute(() -> FileDocumentManager.getInstance().getDocument(queryFile));
            if (queryDocument == null) {
                throw new IOException("Could not open the query file in the IDE: " + queryFile.getPath());
            }
            String contents = ReadAction.compute(queryDocument::getText);
            linkedQueryFiles.attach(cell, file.toNioPath(), linkedPath, contents);
            refreshLinkedDocumentListeners();
            writeNotebookDocument(this::synchronizeNotebookChanges);
            rebuildCells();
            fireModifiedChange(wasModified);
        } catch (IOException e) {
            Messages.showErrorDialog(project, "Could not link query file: " + e.getMessage(), "SPARQL Notebook");
        }
    }

    private static boolean isQueryFile(String fileName) {
        String lowerCaseName = fileName.toLowerCase(Locale.ROOT);
        return lowerCaseName.endsWith(".sparql") || lowerCaseName.endsWith(".rq");
    }

    private void unlinkCell(NotebookCell cell) {
        boolean wasModified = isModified();
        cell.setLinkedFile(null);
        refreshLinkedDocumentListeners();
        writeNotebookDocument();
        rebuildCells();
        fireModifiedChange(wasModified);
    }

    private void addCell(NotebookCell cell) {
        if (notebook == null) {
            return;
        }
        boolean wasModified = isModified();
        notebook.addCell(cell);
        rebuildCells();
        writeNotebookDocument();
        fireModifiedChange(wasModified);
    }

    private void removeCell(int index) {
        if (notebook == null) {
            return;
        }
        boolean wasModified = isModified();
        notebook.removeCell(index);
        refreshLinkedDocumentListeners();
        rebuildCells();
        writeNotebookDocument();
        fireModifiedChange(wasModified);
    }

    private void moveCell(int fromIndex, int toIndex) {
        if (notebook == null || toIndex < 0 || toIndex >= notebook.cells().size()) {
            return;
        }
        boolean wasModified = isModified();
        notebook.moveCell(fromIndex, toIndex);
        rebuildCells();
        writeNotebookDocument();
        fireModifiedChange(wasModified);
    }

    private void writeNotebookDocument() {
        writeNotebookDocument(null, null);
    }

    private void writeNotebookDocument(Runnable afterUpdate) {
        writeNotebookDocument(afterUpdate, null);
    }

    private void writeNotebookDocument(Runnable afterUpdate, Runnable afterSkipped) {
        String serialized = serializer.serialize(notebook);
        long version = externalChangeVersion.get();
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || project.isDisposed() || !file.isValid() || version != externalChangeVersion.get()) {
                if (afterSkipped != null) {
                    afterSkipped.run();
                }
                return;
            }
            boolean wasModified = isModified();
            updatingDocument = true;
            try {
                WriteCommandAction.runWriteCommandAction(project, () -> document.setText(serialized));
            } finally {
                updatingDocument = false;
            }
            clearMessage();
            fireModifiedChange(wasModified);
            if (afterUpdate != null) {
                afterUpdate.run();
            }
        }, ModalityState.defaultModalityState());
    }

    private void exportMarkdown() {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || project.isDisposed()) {
                return;
            }
            exportMarkdownNow();
        }, ModalityState.defaultModalityState());
    }

    private void exportMarkdownNow() {
        if (notebook == null) {
            return;
        }
        try {
            Path notebookPath = file.toNioPath().toAbsolutePath().normalize();
            Path exportPath = MarkdownExporter.defaultOutputPath(notebookPath);
            if (exportPath.equals(notebookPath)
                    || Files.exists(exportPath) && Files.isSameFile(exportPath, notebookPath)) {
                Messages.showErrorDialog(project, "Markdown export cannot replace the notebook file.",
                        "SPARQL Notebook");
                return;
            }

            boolean replacing = Files.exists(exportPath);
            VirtualFile exportFile = replacing
                    ? LocalFileSystem.getInstance().refreshAndFindFileByNioFile(exportPath)
                    : null;
            Document exportDocument = exportFile == null
                    ? null
                    : FileDocumentManager.getInstance().getCachedDocument(exportFile);
            if (exportDocument != null && FileDocumentManager.getInstance().isDocumentUnsaved(exportDocument)) {
                Messages.showErrorDialog(project,
                        "Cannot replace the Markdown export because it has unsaved IDE changes. Save or close it first.",
                        "SPARQL Notebook");
                return;
            }
            if (replacing && Messages.showYesNoDialog(project,
                    "The Markdown export already exists. Replace it?", "Replace Markdown Export",
                    Messages.getQuestionIcon()) != Messages.YES) {
                return;
            }

            Files.writeString(exportPath, new MarkdownExporter().export(notebook));
            if (exportFile != null && exportDocument != null) {
                FileDocumentManager.getInstance().reloadFiles(exportFile);
            }
            VirtualFile parent = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(exportPath.getParent());
            if (parent != null) {
                parent.refresh(false, false);
            }
        } catch (IOException e) {
            Messages.showErrorDialog(project, "Could not export Markdown: " + e.getMessage(), "SPARQL Notebook");
        }
    }


    private void showError(String text) {
        message.setText(text);
        message.setForeground(java.awt.Color.RED.darker());
    }

    private void clearMessage() {
        message.setText(" ");
        message.setForeground(null);
    }

    private void fireModifiedChange(boolean wasModified) {
        boolean isModified = isModified();
        if (wasModified != isModified) {
            propertyChanges.firePropertyChange(MODIFIED_PROPERTY, wasModified, isModified);
        }
    }

    @Override
    public @NotNull JComponent getComponent() {
        return component;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return cellList;
    }

    @Override
    public @NotNull String getName() {
        return "SPARQL Notebook";
    }

    @Override
    public void setState(@NotNull FileEditorState state) {
    }

    @Override
    public @NotNull FileEditorState getState(@NotNull FileEditorStateLevel level) {
        return NotebookEditorState.INSTANCE;
    }

    @Override
    public boolean isModified() {
        return FileDocumentManager.getInstance().isDocumentUnsaved(document);
    }

    @Override
    public boolean isValid() {
        return file.isValid();
    }

    @Override
    public void selectNotify() {
    }

    @Override
    public void deselectNotify() {
    }

    @Override
    public void addPropertyChangeListener(@NotNull PropertyChangeListener listener) {
        propertyChanges.addPropertyChangeListener(listener);
    }

    @Override
    public void removePropertyChangeListener(@NotNull PropertyChangeListener listener) {
        propertyChanges.removePropertyChangeListener(listener);
    }

    @Override
    public @NotNull VirtualFile getFile() {
        return file;
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        cancelAllCellExecutions();
        executionViews.clear();
        document.removeDocumentListener(documentListener);
        linkedDocumentListeners.forEach((linkedDocument, listener) -> linkedDocument.removeDocumentListener(listener));
        linkedDocumentListeners.clear();
        linkedDocuments.clear();
    }

    private static final class CellExecutionView {
        private final JTextArea output = new JTextArea(4, 80);
        private final JScrollPane outputPane = new JScrollPane(output);
        private JButton runButton;
        private Future<?> request;
        private long generation;

        private CellExecutionView() {
            output.setEditable(false);
            output.setLineWrap(false);
            outputPane.setPreferredSize(new Dimension(600, 100));
            outputPane.setVisible(false);
        }
    }

    private enum NotebookEditorState implements FileEditorState {
        INSTANCE;

        @Override
        public boolean canBeMergedWith(@NotNull FileEditorState otherState, @NotNull FileEditorStateLevel level) {
            return otherState == this;
        }
    }
}