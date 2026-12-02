package com.github.tpluscode.sparqlnotebook.execution;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Stream;

public final class LocalRdfSourceResolver {
    public List<Path> resolve(String endpoint, Path notebookFile) throws IOException {
        return resolve(List.of(endpoint), notebookFile);
    }

    public List<Path> resolve(List<String> endpoints, Path notebookFile) throws IOException {
        Objects.requireNonNull(endpoints, "endpoints");
        Objects.requireNonNull(notebookFile, "notebookFile");
        if (endpoints.isEmpty()) {
            throw new IOException("At least one local RDF endpoint is required");
        }

        LinkedHashSet<Path> files = new LinkedHashSet<>();
        for (String endpoint : endpoints) {
            files.addAll(resolvePattern(endpoint, notebookFile));
        }
        return List.copyOf(files);
    }

    private static List<Path> resolvePattern(String endpoint, Path notebookFile) throws IOException {
        if (endpoint == null || endpoint.isBlank()) {
            throw new IOException("Local RDF endpoint path is empty");
        }

        Path pattern = Path.of(endpoint);
        if (!pattern.isAbsolute()) {
            Path notebookDirectory = notebookFile.toAbsolutePath().normalize().getParent();
            if (notebookDirectory == null) {
                throw new IOException("Notebook path has no parent directory");
            }
            pattern = notebookDirectory.resolve(pattern);
        }
        pattern = pattern.toAbsolutePath().normalize();

        if (!hasGlob(pattern)) {
            if (!Files.isRegularFile(pattern)) {
                throw new IOException("Local RDF source does not exist or is not a file: " + pattern.getFileName());
            }
            if (!LocalRdfDatasetLoader.isSupportedFile(pattern)) {
                throw new IOException("Unsupported local RDF file format: " + pattern.getFileName());
            }
            return List.of(pattern);
        }

        Path baseDirectory = baseDirectory(pattern);
        if (baseDirectory == null || baseDirectory.equals(baseDirectory.getRoot())) {
            throw new IOException("Local RDF glob must start below a directory");
        }
        if (!Files.isDirectory(baseDirectory)) {
            throw noMatches(endpoint);
        }

        FileSystem fileSystem = FileSystems.getDefault();
        PathMatcher matcher;
        try {
            matcher = fileSystem.getPathMatcher("glob:" + pattern);
        } catch (PatternSyntaxException e) {
            throw new IOException("Invalid local RDF file pattern", e);
        }

        int maxDepth = pattern.toString().contains("**")
                ? Integer.MAX_VALUE
                : Math.max(1, pattern.getNameCount() - baseDirectory.getNameCount());
        try (Stream<Path> paths = Files.walk(baseDirectory, maxDepth)) {
            List<Path> matches = paths
                    .filter(Files::isRegularFile)
                    .map(path -> path.toAbsolutePath().normalize())
                    .filter(matcher::matches)
                    .filter(LocalRdfDatasetLoader::isSupportedFile)
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
            if (matches.isEmpty()) {
                throw noMatches(endpoint);
            }
            return matches;
        }
    }

    private static Path baseDirectory(Path pattern) {
        Path base = pattern.getRoot();
        if (base == null) {
            return null;
        }
        for (Path component : pattern) {
            if (containsGlob(component.toString())) {
                return base;
            }
            base = base.resolve(component);
        }
        return base;
    }

    private static boolean hasGlob(Path path) {
        for (Path component : path) {
            if (containsGlob(component.toString())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsGlob(String component) {
        return component.indexOf('*') >= 0 || component.indexOf('?') >= 0
                || component.indexOf('[') >= 0 || component.indexOf('{') >= 0;
    }

    private static IOException noMatches(String endpoint) {
        return new IOException("No supported RDF files found for local endpoint pattern: " + endpoint);
    }
}