package com.github.tpluscode.sparqlnotebook.editor;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManagerListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public final class NotebookFileDocumentManagerListener implements FileDocumentManagerListener {
    @Override
    public void beforeDocumentSaving(@NotNull Document document) {
        VirtualFile file = FileDocumentManager.getInstance().getFile(document);
        if (file == null || file.getFileType() != NotebookFileType.INSTANCE) {
            return;
        }
        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            for (FileEditor editor : FileEditorManager.getInstance(project).getAllEditors()) {
                if (editor instanceof NotebookFileEditor notebookEditor && editor.getFile().equals(file)) {
                    try {
                        List<Path> recoveryFiles = notebookEditor.saveLinkedFiles();
                        if (!recoveryFiles.isEmpty()) {
                            String paths = String.join("\n", recoveryFiles.stream().map(Path::toString).toList());
                            String message = "Linked query edits were preserved in recovery files. "
                                    + "Reconcile them manually:\n" + paths;
                            ApplicationManager.getApplication().invokeLater(() ->
                                    Messages.showInfoMessage(project, message, "SPARQL Notebook"));
                        }
                    } catch (IOException e) {
                        String error = "Could not preserve linked query edits: " + e.getMessage();
                        ApplicationManager.getApplication().invokeLater(() ->
                                Messages.showErrorDialog(project, error, "SPARQL Notebook"));
                    }
                    return;
                }
            }
        }
    }
}