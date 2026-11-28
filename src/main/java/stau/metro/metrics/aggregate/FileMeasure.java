package stau.metro.metrics.aggregate;

import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.psi.PsiFile;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.LineCounts;

/** What a file adds to a package, module or project, and which files give those a row. */
public enum FileMeasure {
    LINES,
    /** Lines that are not comment-only; plain text files are not source and give no row. */
    SOURCE_LINES,
    TODO_ITEMS,
    FILES;

    boolean hasRow(PsiFile file) {
        return this != SOURCE_LINES || file.getFileType() != PlainTextFileType.INSTANCE;
    }

    int amount(PsiFile file, CurrentFileCache cache) {
        return switch (this) {
            case LINES -> LineCounts.countLines(file);
            case SOURCE_LINES -> LineCounts.countLines(file) - cache.commentOnlyLines(file);
            case TODO_ITEMS -> cache.todoItemsCount(file);
            case FILES -> 1;
        };
    }
}
