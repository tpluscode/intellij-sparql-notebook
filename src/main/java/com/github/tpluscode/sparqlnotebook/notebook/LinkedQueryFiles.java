package com.github.tpluscode.sparqlnotebook.notebook;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class LinkedQueryFiles {
    private final Map<Path, String> synchronizedContents = new LinkedHashMap<>();
    private final Set<Path> unresolvedConflicts = new HashSet<>();

    public enum SyncAction {
        UNCHANGED,
        NOTEBOOK_TO_QUERY,
        QUERY_TO_NOTEBOOK,
        MERGE
    }

    public static String referenceFor(Path notebookFile, Path queryFile) {
        Path notebookDirectory = notebookFile.toAbsolutePath().normalize().getParent();
        Path absoluteQueryFile = queryFile.toAbsolutePath().normalize();
        return absoluteQueryFile.startsWith(notebookDirectory)
                ? notebookDirectory.relativize(absoluteQueryFile).toString()
                : absoluteQueryFile.toString();
    }

    public void attach(NotebookCell cell, Path notebookFile, String linkedFile) throws IOException {
        Path notebookPath = notebookFile.toAbsolutePath().normalize();
        Path queryFile = resolve(notebookPath, linkedFile);
        if (!Files.isRegularFile(queryFile)) {
            throw new LinkedFileConflictException("Linked query file is missing: " + queryFile);
        }
        attachResolved(cell, notebookPath, linkedFile, queryFile, Files.readString(queryFile));
    }

    public void attach(NotebookCell cell, Path notebookFile, String linkedFile, String contents) throws IOException {
        Path notebookPath = notebookFile.toAbsolutePath().normalize();
        Path queryFile = resolve(notebookPath, linkedFile);
        if (!Files.isRegularFile(queryFile)) {
            throw new LinkedFileConflictException("Linked query file is missing: " + queryFile);
        }
        attachResolved(cell, notebookPath, linkedFile, queryFile, contents);
    }

    private void attachResolved(NotebookCell cell, Path notebookPath, String linkedFile, Path queryFile,
                                String contents) throws IOException {
        String known = synchronizedContents.get(queryFile);
        boolean sameLinkedFile = cell.linkedFile() != null
                && resolve(notebookPath, cell.linkedFile()).equals(queryFile);
        boolean preserveCellContents = sameLinkedFile && !cell.value().equals(contents);
        if (known == null && !unresolvedConflicts.contains(queryFile)) {
            synchronizedContents.put(queryFile, contents);
        } else if (known != null && !known.equals(contents)) {
            unresolvedConflicts.add(queryFile);
        }
        if (preserveCellContents) {
            unresolvedConflicts.add(queryFile);
        }
        cell.setLinkedFile(linkedFile);
        if (!preserveCellContents) {
            cell.setValue(contents);
        }
    }

    public void load(Notebook notebook, Path notebookFile) throws IOException {
        Path notebookPath = notebookFile.toAbsolutePath().normalize();
        Map<Path, String> loaded = new LinkedHashMap<>();
        Map<NotebookCell, Path> cellPaths = new IdentityHashMap<>();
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
            String previous = loaded.putIfAbsent(queryFile, contents);
            if (previous != null && !previous.equals(contents)) {
                throw new LinkedFileConflictException("Linked query file changed while loading: " + queryFile);
            }
            cellPaths.put(cell, queryFile);
        }
        synchronizedContents.clear();
        synchronizedContents.putAll(loaded);
        unresolvedConflicts.clear();
        for (Map.Entry<NotebookCell, Path> entry : cellPaths.entrySet()) {
            Path queryFile = entry.getValue();
            if (!Objects.equals(entry.getKey().value(), loaded.get(queryFile))) {
                unresolvedConflicts.add(queryFile);
                synchronizedContents.remove(queryFile);
            }
        }
    }

    public SyncAction decide(NotebookCell cell, Path notebookFile, String queryContents) throws IOException {
        Path notebookPath = notebookFile.toAbsolutePath().normalize();
        if (cell.linkedFile() == null) {
            return SyncAction.UNCHANGED;
        }
        Path queryFile = resolve(notebookPath, cell.linkedFile());
        String baseline = synchronizedContents.get(queryFile);
        if (baseline == null || unresolvedConflicts.contains(queryFile)) {
            return cell.value().equals(queryContents) ? SyncAction.UNCHANGED : SyncAction.MERGE;
        }

        boolean notebookChanged = !cell.value().equals(baseline);
        boolean queryChanged = !queryContents.equals(baseline);
        if (!notebookChanged && !queryChanged) {
            return SyncAction.UNCHANGED;
        }
        if (notebookChanged && queryChanged) {
            return cell.value().equals(queryContents) ? SyncAction.UNCHANGED : SyncAction.MERGE;
        }
        return notebookChanged ? SyncAction.NOTEBOOK_TO_QUERY : SyncAction.QUERY_TO_NOTEBOOK;
    }

    public void markSynchronized(Path queryFile, String contents) {
        Path normalizedPath = queryFile.toAbsolutePath().normalize();
        synchronizedContents.put(normalizedPath, contents);
        unresolvedConflicts.remove(normalizedPath);
    }

    public String synchronizedContents(Path queryFile) {
        return synchronizedContents.get(queryFile.toAbsolutePath().normalize());
    }

    public void markConflict(Path queryFile) {
        unresolvedConflicts.add(queryFile.toAbsolutePath().normalize());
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
                    || Files.exists(resolved, LinkOption.NOFOLLOW_LINKS)
                    && Files.exists(notebookFile, LinkOption.NOFOLLOW_LINKS)
                    && Files.isSameFile(resolved, notebookFile)) {
                throw new LinkedFileConflictException("A notebook cannot be its own linked query file");
            }
            return resolved;
        } catch (InvalidPathException e) {
            throw new LinkedFileConflictException("Invalid linked query file path: " + linkedFile, e);
        }
    }

}