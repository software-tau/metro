package stau.metro.breakdown;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A line of the code that a popup shows, and where to go in it.
///
/// @param offset where in the file
/// @param number from 1
/// @param code   the text of the line, short and without its indentation
public record CodeLine(@NotNull VirtualFile file, int offset, int number, @NotNull String code) {

    private static final int MAX_CODE = 100;

    /// The line where the element is: that of its name, for a declaration. Reads PSI.
    static @NotNull CodeLine of(@NotNull PsiElement element) {
        final PsiFile file = element.getContainingFile();
        final Document document = file.getFileDocument();
        final int offset = Math.min(element.getTextOffset(), document.getTextLength());
        final int line = document.getLineNumber(offset);
        return new CodeLine(file.getOriginalFile().getViewProvider().getVirtualFile(), offset, line + 1,
                codeOf(document, line));
    }

    /// The lines where the elements are, each one once, in the order of the elements. Reads PSI.
    static @NotNull List<CodeLine> of(@NotNull Collection<? extends PsiElement> elements) {
        final Map<VirtualFile, Map<Integer, CodeLine>> lines = new LinkedHashMap<>();
        for (final PsiElement element : elements) {
            final CodeLine line = of(element);
            lines.computeIfAbsent(line.file(), file -> new LinkedHashMap<>()).putIfAbsent(line.number(), line);
        }
        final List<CodeLine> all = new ArrayList<>();
        lines.values().forEach(ofFile -> all.addAll(ofFile.values()));
        return all;
    }

    private static String codeOf(Document document, int line) {
        final String code = document.getText(new TextRange(document.getLineStartOffset(line),
                document.getLineEndOffset(line))).strip().replaceAll("\\s+", " ");
        return code.length() <= MAX_CODE ? code : code.substring(0, MAX_CODE - 1).stripTrailing() + '…';
    }
}
