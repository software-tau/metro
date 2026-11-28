package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;

/// Where the code of an element is and how many lines it spans, read once in a read action.
///
/// @param packageName the package its file declares; empty for the default package
/// @param path        the path of its file, which tells apart two files of the same name
/// @param start       the offset where the element starts in its file
/// @param end         the offset where it ends
/// @param lines       the lines it spans: its last line - its first line + 1
record CodeSpan(@NotNull String packageName, @NotNull String path, int start, int end, int lines) {

    /// @return the name of the file, without its directories
    @NotNull String fileName() {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
