package stau.metro.newcode;

import com.intellij.diff.comparison.ComparisonManager;
import com.intellij.diff.comparison.ComparisonPolicy;
import com.intellij.diff.comparison.DiffTooBigException;
import com.intellij.diff.fragments.LineFragment;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/// Which lines of a text are not in another version of it, as the marks at the side of the editor show them.
final class ChangedRanges {

    /// Every line.
    static final ChangedRanges ALL = new ChangedRanges(List.of(new TextRange(0, Integer.MAX_VALUE)));

    // the lines that changed or are new, and an empty one between two lines where some were deleted
    private final List<TextRange> ranges;

    private ChangedRanges(@NotNull List<TextRange> ranges) {
        this.ranges = ranges;
    }

    static @NotNull ChangedRanges between(@NotNull CharSequence before, @NotNull CharSequence now) {
        final ProgressIndicator progress = ProgressManager.getInstance().getProgressIndicator();
        try {
            final List<LineFragment> changed = ComparisonManager.getInstance().compareLines(before, now,
                    ComparisonPolicy.DEFAULT, progress == null ? new EmptyProgressIndicator() : progress);
            return new ChangedRanges(changed.stream()
                    .map(each -> new TextRange(each.getStartOffset2(), each.getEndOffset2())).toList());
        } catch (DiffTooBigException e) {
            // two texts with so little in common that the platform does not tell the difference
            return ALL;
        }
    }

    /// Whether some line of the range is not the same one, or was deleted from the middle of it.
    boolean touch(@NotNull TextRange range) {
        return ranges.stream().anyMatch(changed ->
                changed.getStartOffset() < range.getEndOffset() && range.getStartOffset() < changed.getEndOffset());
    }
}
