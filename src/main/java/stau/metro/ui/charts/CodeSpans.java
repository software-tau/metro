package stau.metro.ui.charts;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.metrics.psi.ElementLocation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The code of the elements of the map: where it is and how many lines it spans.
final class CodeSpans {

    private CodeSpans() {
    }

    /// Called in a read action. The range is the one of the element, not the one the pointer keeps: for a Java
    /// class or method that is the range of its name.
    ///
    /// @return null when the pointer no longer finds its element, or the element is in no file
    static @Nullable CodeSpan of(@NotNull SmartPsiElementPointer<?> pointer) {
        final PsiElement element = pointer.getElement();
        if (element == null) {
            return null;
        }
        final PsiFile file = element.getContainingFile();
        final VirtualFile virtualFile = pointer.getVirtualFile();
        final TextRange range = element.getTextRange();
        if (file == null || virtualFile == null || range == null) {
            return null;
        }
        final CharSequence text = file.getViewProvider().getContents();
        return new CodeSpan(ElementLocation.packageNameOf(element), virtualFile.getPath(), range.getStartOffset(),
                range.getEndOffset(), physicalLines(text, range.getStartOffset(), range.getEndOffset()));
    }

    /// Called in a read action; checks for cancellation before each pointer.
    ///
    /// @return the span of each element whose code was found, by its name
    static @NotNull Map<String, CodeSpan> read(
            @NotNull List<Map.Entry<String, SmartPsiElementPointer<?>>> pointers) {
        final Map<String, CodeSpan> spans = new HashMap<>();
        for (Map.Entry<String, SmartPsiElementPointer<?>> entry : pointers) {
            ProgressManager.checkCanceled();
            final CodeSpan span = of(entry.getValue());
            if (span != null) {
                spans.put(entry.getKey(), span);
            }
        }
        return spans;
    }

    /// @return 1 + the line breaks ('\n') of the text from start (inclusive) to end (exclusive)
    static int physicalLines(@NotNull CharSequence text, int start, int end) {
        int lines = 1;
        final int last = Math.min(end, text.length());
        for (int i = Math.max(0, start); i < last; i++) {
            if (text.charAt(i) == '\n') {
                lines++;
            }
        }
        return lines;
    }

    /// @return for each element, its lines without those of the elements nested directly in it; never less than 1
    static @NotNull Map<String, Integer> ownLines(@NotNull Map<String, CodeSpan> spans) {
        final Map<String, List<Map.Entry<String, CodeSpan>>> byFile = new HashMap<>();
        for (Map.Entry<String, CodeSpan> entry : spans.entrySet()) {
            byFile.computeIfAbsent(entry.getValue().path(), path -> new ArrayList<>()).add(entry);
        }
        final Comparator<Map.Entry<String, CodeSpan>> outerFirst =
                Comparator.<Map.Entry<String, CodeSpan>>comparingInt(entry -> entry.getValue().start())
                        .thenComparing(entry -> entry.getValue().end(), Comparator.reverseOrder())
                        .thenComparing(Map.Entry::getKey);
        final Map<String, Integer> own = new HashMap<>();
        for (List<Map.Entry<String, CodeSpan>> file : byFile.values()) {
            file.sort(outerFirst);
            final Deque<Map.Entry<String, CodeSpan>> open = new ArrayDeque<>();
            for (Map.Entry<String, CodeSpan> entry : file) {
                final CodeSpan span = entry.getValue();
                while (!open.isEmpty() && open.peek().getValue().end() < span.end()) {
                    open.pop();
                }
                if (!open.isEmpty()) {
                    own.merge(open.peek().getKey(), -span.lines(), Integer::sum);
                }
                own.merge(entry.getKey(), span.lines(), Integer::sum);
                open.push(entry);
            }
        }
        own.replaceAll((name, lines) -> Math.max(1, lines));
        return own;
    }
}
