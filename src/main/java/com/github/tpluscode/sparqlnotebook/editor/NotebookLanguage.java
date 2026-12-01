package com.github.tpluscode.sparqlnotebook.editor;

import com.intellij.lang.Language;

public final class NotebookLanguage extends Language {
    public static final NotebookLanguage INSTANCE = new NotebookLanguage();

    private NotebookLanguage() {
        super("SPARQL_NOTEBOOK");
    }
}