package com.github.tpluscode.sparqlnotebook.notebook;

import java.io.IOException;

public final class LinkedFileConflictException extends IOException {
    public LinkedFileConflictException(String message) {
        super(message);
    }

    public LinkedFileConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}