package com.github.tpluscode.sparqlnotebook.notebook;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class Notebook {
    private final List<NotebookCell> cells;

    private Notebook(List<NotebookCell> cells) {
        this.cells = new ArrayList<>(cells);
    }

    public static Notebook empty() {
        return new Notebook(List.of());
    }

    static Notebook of(List<NotebookCell> cells) {
        return new Notebook(cells);
    }

    public List<NotebookCell> cells() {
        return Collections.unmodifiableList(cells);
    }

    public void addCell(NotebookCell cell) {
        cells.add(Objects.requireNonNull(cell));
    }

    public void removeCell(int index) {
        cells.remove(index);
    }

    public void moveCell(int fromIndex, int toIndex) {
        if (fromIndex < 0 || fromIndex >= cells.size() || toIndex < 0 || toIndex >= cells.size()) {
            throw new IndexOutOfBoundsException("Cell index is outside the notebook");
        }
        NotebookCell cell = cells.remove(fromIndex);
        cells.add(toIndex, cell);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Notebook notebook)) {
            return false;
        }
        return cells.equals(notebook.cells);
    }

    @Override
    public int hashCode() {
        return cells.hashCode();
    }
}