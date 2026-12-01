package com.github.tpluscode.sparqlnotebook.notebook;

public final class NotebookFormatException extends RuntimeException {
    public NotebookFormatException(String message) {
        super(message);
    }

    public NotebookFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}