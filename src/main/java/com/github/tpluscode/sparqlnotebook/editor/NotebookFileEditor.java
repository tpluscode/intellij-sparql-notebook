package com.github.tpluscode.sparqlnotebook.editor;

import com.github.tpluscode.sparqlnotebook.notebook.LinkedQueryFiles;
import com.github.tpluscode.sparqlnotebook.notebook.LinkedFileConflictException;
import com.github.tpluscode.sparqlnotebook.notebook.MarkdownExporter;
import com.github.tpluscode.sparqlnotebook.notebook.Notebook;
import com.github.tpluscode.sparqlnotebook.notebook.NotebookCell;
import com.github.tpluscode.sparqlnotebook.notebook.NotebookFormatException;
import com.github.tpluscode.sparqlnotebook.notebook.NotebookSerializer;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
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
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

public final class NotebookFileEditor extends UserDataHolderBase implements FileEditor {
    private static final String MODIFIED_PROPERTY = "modified";

    private final Project project;
    private final VirtualFile file;
    private final Document document;
    private final NotebookSerializer serializer = new NotebookSerializer();
    private final LinkedQueryFiles linkedQueryFiles = new LinkedQueryFiles();
    private final PropertyChangeSupport propertyChanges = new PropertyChangeSupport(this);
    private final JPanel component = new JPanel(new BorderLayout());
    private final JPanel cellList = new JPanel();
    private final JLabel message = new JLabel(" ");
    private Notebook notebook;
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

        cellList.setLayout(new BoxLayout(cellList, BoxLayout.Y_AXIS));
        message.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        component.add(toolbar, BorderLayout.NORTH);
        component.add(new JScrollPane(cellList), BorderLayout.CENTER);
        component.add(message, BorderLayout.SOUTH);
        component.setPreferredSize(new Dimension(700, 500));

        try {
            notebook = deserializeDocument();
            Notebook loadedNotebook = serializer.deserialize(serializer.serialize(notebook));
            linkedQueryFiles.load(loadedNotebook, file.toNioPath());
            if (!loadedNotebook.equals(notebook)) {
                int choice = Messages.showYesNoCancelDialog(project,
                        "Linked query files differ from their notebook cells. Which contents should be used?",
                        "Linked Query Files", "Use Linked Files", "Keep Notebook Cells", "Cancel", null);
                if (choice == Messages.YES) {
                    notebook = loadedNotebook;
                    writeNotebookDocument();
                } else if (choice != Messages.NO) {
                    notebook = null;
                    showError("Notebook opening canceled; its contents were not changed.");
                    return;
                }
            }
            rebuildCells();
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
            rebuildCells();
        } catch (NotebookFormatException e) {
            notebook = null;
            rebuildCells();
            showError("Notebook JSON is currently invalid: " + e.getMessage());
        }
    }

    private void rebuildCells() {
        cellList.removeAll();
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
        if (cell.kind() == NotebookCell.CODE) {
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
        panel.add(new JScrollPane(textArea), BorderLayout.CENTER);
        return panel;
    }

    private void updateCell(NotebookCell cell, String value) {
        if (notebook == null || updatingDocument || value.equals(cell.value())) {
            return;
        }
        boolean wasModified = isModified();
        cell.setValue(value);
        writeNotebookDocument();
        fireModifiedChange(wasModified);
    }

    private void linkCell(NotebookCell cell) {
        String path = Messages.showInputDialog(project, "Path to an existing .sparql or .rq file:",
                "Link Query File", null, cell.linkedFile(), null);
        if (path == null) {
            return;
        }
        if (!cell.value().isEmpty() && Messages.showYesNoDialog(project,
                "Linking replaces the cell text with the query file contents. Continue?",
                "Link Query File", null) != Messages.YES) {
            return;
        }
        try {
            boolean wasModified = isModified();
            linkedQueryFiles.attach(cell, file.toNioPath(), path);
            writeNotebookDocument();
            rebuildCells();
            fireModifiedChange(wasModified);
        } catch (IOException e) {
            Messages.showErrorDialog(project, "Could not link query file: " + e.getMessage(), "SPARQL Notebook");
        }
    }

    private void unlinkCell(NotebookCell cell) {
        boolean wasModified = isModified();
        cell.setLinkedFile(null);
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
        String serialized = serializer.serialize(notebook);
        long version = externalChangeVersion.get();
        ApplicationManager.getApplication().invokeLater(() -> {
            if (disposed || project.isDisposed() || !file.isValid() || version != externalChangeVersion.get()) {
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
        }, ModalityState.defaultModalityState());
    }

    private void exportMarkdown() {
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

    List<Path> saveLinkedFiles() throws IOException {
        if (notebook == null) {
            return List.of();
        }
        List<Path> recoveryFiles = linkedQueryFiles.save(notebook, file.toNioPath());
        for (Path recoveryFile : recoveryFiles) {
            VirtualFile parent = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(recoveryFile.getParent());
            if (parent != null) {
                parent.refresh(false, false);
            }
        }
        return recoveryFiles;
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
        disposed = true;
        document.removeDocumentListener(documentListener);
    }

    private enum NotebookEditorState implements FileEditorState {
        INSTANCE;

        @Override
        public boolean canBeMergedWith(@NotNull FileEditorState otherState, @NotNull FileEditorStateLevel level) {
            return otherState == this;
        }
    }
}