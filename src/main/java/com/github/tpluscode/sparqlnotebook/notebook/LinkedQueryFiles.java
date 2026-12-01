package com.github.tpluscode.sparqlnotebook.notebook;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class LinkedQueryFiles {
    private final Map<Path, String> originalContents = new LinkedHashMap<>();
    private final Map<RecoveryKey, Path> recoveryFiles = new LinkedHashMap<>();

    public void attach(NotebookCell cell, Path notebookFile, String linkedFile) throws IOException {
        Path queryFile = resolve(notebookFile.toAbsolutePath().normalize(), linkedFile);
        if (!Files.isRegularFile(queryFile)) {
            throw new LinkedFileConflictException("Linked query file is missing: " + queryFile);
        }
        String contents = Files.readString(queryFile);
        String known = originalContents.get(queryFile);
        if (known != null && !known.equals(contents)) {
            throw new LinkedFileConflictException("Linked query file changed outside the notebook: " + queryFile);
        }
        originalContents.put(queryFile, contents);
        cell.setLinkedFile(linkedFile);
        cell.setValue(contents);
    }

    public void load(Notebook notebook, Path notebookFile) throws IOException {
        Path notebookPath = notebookFile.toAbsolutePath().normalize();
        Map<Path, String> loaded = new LinkedHashMap<>();
        Map<NotebookCell, String> cellContents = new IdentityHashMap<>();
        for (NotebookCell cell : notebook.cells()) {
            String linkedFile = cell.linkedFile();
            if (linkedFile == null) {
                continue;
            }
            Path queryFile = resolve(notebookPath, linkedFile);
            if (!Files.isRegularFile(queryFile)) {
                throw new LinkedFileConflictException("Linked query file is missing: " + queryFile);
            }
            String contents = Files.readString(queryFile);
            loaded.put(queryFile, contents);
            cellContents.put(cell, contents);
        }
        for (Map.Entry<NotebookCell, String> entry : cellContents.entrySet()) {
            entry.getKey().setValue(entry.getValue());
        }
        originalContents.clear();
        originalContents.putAll(loaded);
    }

    public List<Path> save(Notebook notebook, Path notebookFile) throws IOException {
        Path notebookPath = notebookFile.toAbsolutePath().normalize();
        Map<Path, String> requestedContents = new LinkedHashMap<>();
        for (NotebookCell cell : notebook.cells()) {
            String linkedFile = cell.linkedFile();
            if (linkedFile == null) {
                continue;
            }
            Path queryFile = resolve(notebookPath, linkedFile);
            String original = originalContents.get(queryFile);
            if (original == null) {
                throw new LinkedFileConflictException("Linked query file was not loaded: " + queryFile);
            }
            String previous = requestedContents.putIfAbsent(queryFile, cell.value());
            if (previous != null && !previous.equals(cell.value())) {
                throw new LinkedFileConflictException("Multiple cells have conflicting content for " + queryFile);
            }
        }

        List<Path> createdRecoveryFiles = new ArrayList<>();
        for (Map.Entry<Path, String> entry : requestedContents.entrySet()) {
            Path queryFile = entry.getKey();
            String original = originalContents.get(queryFile);
            if (!entry.getValue().equals(original)) {
                RecoveryKey key = new RecoveryKey(queryFile, entry.getValue());
                Path recoveryFile = recoveryFiles.get(key);
                if (recoveryFile == null || !isRecoveryCopy(recoveryFile, entry.getValue())) {
                    recoveryFile = createRecoveryFile(queryFile, entry.getValue());
                    recoveryFiles.put(key, recoveryFile);
                    createdRecoveryFiles.add(recoveryFile);
                }
            }
        }

        return List.copyOf(createdRecoveryFiles);
    }

    private static boolean isRecoveryCopy(Path recoveryFile, String contents) throws IOException {
        return Files.isRegularFile(recoveryFile, LinkOption.NOFOLLOW_LINKS)
                && Files.readString(recoveryFile).equals(contents);
    }

    private static Path createRecoveryFile(Path linkedFile, String contents) throws IOException {
        String fileName = linkedFile.getFileName().toString();
        String extension = fileName.substring(fileName.lastIndexOf('.'));
        Path recoveryFile = Files.createTempFile(linkedFile.getParent(), "sparql-notebook-recovery-", extension);
        try {
            Files.writeString(recoveryFile, contents);
            return recoveryFile;
        } catch (IOException e) {
            try {
                Files.deleteIfExists(recoveryFile);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    private record RecoveryKey(Path linkedFile, String contents) {
    }

    private static Path resolve(Path notebookFile, String linkedFile) throws IOException {
        try {
            Path path = Path.of(linkedFile);
            Path resolved = path.isAbsolute() ? path : notebookFile.getParent().resolve(path);
            resolved = resolved.toAbsolutePath().normalize();
            if (resolved.getFileName() == null) {
                throw new LinkedFileConflictException("Linked query file must name a file: " + linkedFile);
            }
            String name = resolved.getFileName().toString().toLowerCase(Locale.ROOT);
            if (!name.endsWith(".sparql") && !name.endsWith(".rq")) {
                throw new LinkedFileConflictException("Linked query file must end in .sparql or .rq: " + linkedFile);
            }
            if (resolved.equals(notebookFile)
                    || Files.exists(resolved) && Files.exists(notebookFile) && Files.isSameFile(resolved, notebookFile)) {
                throw new LinkedFileConflictException("A notebook cannot be its own linked query file");
            }
            return resolved;
        } catch (InvalidPathException e) {
            throw new LinkedFileConflictException("Invalid linked query file path: " + linkedFile, e);
        }
    }

}