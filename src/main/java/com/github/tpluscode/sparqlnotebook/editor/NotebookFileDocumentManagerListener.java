package com.github.tpluscode.sparqlnotebook.editor;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileDocumentManagerListener;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

public final class NotebookFileDocumentManagerListener implements FileDocumentManagerListener {
    @Override
    public void beforeDocumentSaving(@NotNull Document document) {
        VirtualFile file = FileDocumentManager.getInstance().getFile(document);
        if (file == null) {
            return;
        }
        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            for (FileEditor editor : FileEditorManager.getInstance(project).getAllEditors()) {
                if (editor instanceof NotebookFileEditor notebookEditor) {
                    notebookEditor.synchronizeAfterDocumentSave(document);
                }
            }
        }
    }
}