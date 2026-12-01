package com.github.tpluscode.sparqlnotebook.notebook;

import java.nio.file.Path;

public final class MarkdownExporter {
    public static Path defaultOutputPath(Path notebookFile) {
        Path absolutePath = notebookFile.toAbsolutePath().normalize();
        String fileName = absolutePath.getFileName().toString();
        int extensionIndex = fileName.lastIndexOf('.');
        String baseName = extensionIndex > 0 ? fileName.substring(0, extensionIndex) : fileName;
        return absolutePath.resolveSibling(baseName + ".md");
    }

    public String export(Notebook notebook) {
        StringBuilder markdown = new StringBuilder();
        for (NotebookCell cell : notebook.cells()) {
            if (cell.kind() == NotebookCell.MARKDOWN) {
                markdown.append(cell.value()).append('\n');
            } else {
                String query = cell.value();
                if (cell.linkedFile() != null) {
                    query = query.replaceFirst("^# from file.*\n", "");
                }
                markdown.append("\n```sparql\n").append(query).append("\n```\n");
            }
        }
        return markdown.toString();
    }
}