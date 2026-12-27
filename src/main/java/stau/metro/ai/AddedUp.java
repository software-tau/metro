package stau.metro.ai;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.breakdown.MetricBreakdown.Part;
import stau.metro.i18n.MetroBundle;

import java.util.ArrayList;
import java.util.List;

/// What adds up to the value of a metric for an element ([MetricBreakdown]), for the prompt.
final class AddedUp {

    /// How many parts are told: those that add the most. The rest are summed up in one line.
    static final int MAX_PARTS = 20;

    private AddedUp() {
    }

    /// A text for each part of the code that adds to the value, in the order of the code; empty when the metric is not
    /// told in parts or the code adds up to another value now, and the prompt says nothing of it. In a read action, off
    /// the EDT.
    ///
    /// @param element the declaration of the method, class or interface
    static @NotNull List<String> linesOf(@NotNull PsiElement element, @NotNull PromptValue value) {
        final MetricBreakdown breakdown = MetricBreakdown.of(value.metric(), element);
        if (breakdown == null || breakdown.value() != value.value()) {
            return List.of();
        }
        final List<Part> largest = breakdown.largestFirst().stream().limit(MAX_PARTS).toList();
        final List<String> lines = new ArrayList<>(
                breakdown.parts().stream().filter(largest::contains).map(AddedUp::line).toList());
        final int left = breakdown.parts().size() - largest.size();
        if (left > 0) {
            lines.add(MetroBundle.message("ai.prompt.added.up.more", left,
                    breakdown.value() - largest.stream().mapToInt(Part::amount).sum()));
        }
        return lines;
    }

    private static @Nls String line(Part part) {
        return MetroBundle.message("ai.prompt.added.up.part", part.amount(), Integer.toString(part.line()),
                MarkdownCode.span(part.code()), part.reason());
    }
}
