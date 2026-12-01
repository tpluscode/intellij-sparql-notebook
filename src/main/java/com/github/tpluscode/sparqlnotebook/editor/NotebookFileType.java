package com.github.tpluscode.sparqlnotebook.editor;

import com.intellij.openapi.fileTypes.LanguageFileType;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;

public final class NotebookFileType extends LanguageFileType {
    public static final NotebookFileType INSTANCE = new NotebookFileType();

    private NotebookFileType() {
        super(NotebookLanguage.INSTANCE);
    }

    @Override
    public @NotNull String getName() {
        return "SPARQL Notebook";
    }

    @Override
    public @NotNull String getDescription() {
        return "SPARQL notebook";
    }

    @Override
    public @NotNull String getDefaultExtension() {
        return "sparqlbook";
    }

    @Override
    public Icon getIcon() {
        return null;
    }
}