package com.github.tpluscode.sparqlnotebook.notebook;

public final class MarkdownExporter {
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