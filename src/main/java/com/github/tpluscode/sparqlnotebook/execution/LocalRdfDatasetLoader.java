package com.github.tpluscode.sparqlnotebook.execution;

import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public final class LocalRdfDatasetLoader {
    public Dataset load(List<Path> files) throws IOException {
        if (files == null || files.isEmpty()) {
            throw new IOException("At least one local RDF source is required");
        }

        Dataset dataset = DatasetFactory.create();
        try {
            for (Path file : files) {
                Lang lang = languageFor(file);
                if (lang == null) {
                    throw new IOException("Unsupported local RDF file format: " + file.getFileName());
                }
                try (InputStream input = Files.newInputStream(file)) {
                    RDFParser.create()
                            .source(input)
                            .lang(lang)
                            .base(file.toUri().toString())
                            .parse(dataset.asDatasetGraph());
                } catch (RuntimeException e) {
                    throw new IOException("Could not parse local RDF source: " + file.getFileName(), e);
                }
            }
            return dataset;
        } catch (IOException | RuntimeException e) {
            dataset.close();
            throw e;
        }
    }

    static boolean isSupportedFile(Path file) {
        return languageFor(file) != null;
    }

    private static Lang languageFor(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".ttl")) {
            return Lang.TURTLE;
        }
        if (name.endsWith(".nt")) {
            return Lang.NTRIPLES;
        }
        if (name.endsWith(".rdf")) {
            return Lang.RDFXML;
        }
        if (name.endsWith(".trig")) {
            return Lang.TRIG;
        }
        if (name.endsWith(".nq")) {
            return Lang.NQUADS;
        }
        return null;
    }
}