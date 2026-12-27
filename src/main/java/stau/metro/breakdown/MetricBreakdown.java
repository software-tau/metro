package stau.metro.breakdown;

import com.intellij.openapi.editor.Document;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.FileRowKeys;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/// What adds up to the value of a metric for an element, as its code is now: each thing that counts, how much and why.
///
/// The parts are told by the computation that a run does, while it counts, so their amounts always add up to the value
/// ([PartCollector]). Some metrics are told in parts ([#supports]): the cyclomatic and the cognitive complexity and the
/// nested block depth of a method, and the weighted method complexity and the total cognitive complexity of a class.
///
/// Immutable, and safe to keep: it holds no PSI but smart pointers. [BreakdownPopup] shows it.
public final class MetricBreakdown {

    /// The metrics whose values are told in parts: first those of a method and then those of a class.
    public static final List<Metric> METRICS = List.of(
            MethodMetrics.CYCLOMATIC_COMPLEXITY, MethodMetrics.COGNITIVE_COMPLEXITY, MethodMetrics.NESTING_DEPTH,
            ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY);

    private static final Set<String> IDS = METRICS.stream().map(Metric::getId).collect(Collectors.toUnmodifiableSet());

    /// Something that counts.
    ///
    /// @param amount  how much of the value it is; never 0
    /// @param nesting how much of the amount comes from being nested in other parts; 0 if the metric does not count that
    /// @param reason  why it counts, in a few words: `if, 2 for nesting`
    /// @param code    the beginning of its code, in one line: `if (a > b && c)`
    /// @param line    its line in the file, from 1
    /// @param place   where it is; its element may be gone when the code changes
    public record Part(int amount, int nesting, @NotNull @Nls String reason, @NotNull String code, int line,
                       @NotNull SmartPsiElementPointer<PsiElement> place) {
    }

    private final Metric metric;
    private final SmartPsiElementPointer<PsiElement> element;
    private final String name;
    private final int value;
    private final List<Part> parts;

    private MetricBreakdown(Metric metric, PsiElement element, String name, int value, List<Part> parts) {
        this.metric = metric;
        this.element = SmartPointerManager.createPointer(element);
        this.name = name;
        this.value = value;
        this.parts = List.copyOf(parts);
    }

    /// Whether the values of the metric are told in parts ([#METRICS]).
    public static boolean supports(@NotNull Metric metric) {
        return IDS.contains(metric.getId());
    }

    /// The breakdown of the value of the metric for the element that has the row: a method or a class of Java, or the
    /// declaration of a row of Kotlin (the class itself for its initialization, the file for its file class).
    ///
    /// To be called inside a read action, off the EDT and with the indexes ready: it may resolve names.
    ///
    /// @return `null` if the metric is not told in parts or the element has no value for it
    public static @Nullable MetricBreakdown of(@NotNull Metric metric, @NotNull PsiElement element) {
        final PsiFile file = supports(metric) ? element.getContainingFile() : null;
        if (file == null) {
            return null;
        }
        final PartsOfFile parts = new PartsOfFile(file);
        final LanguageSupport support = file instanceof PsiJavaFile ? null : LanguageSupport.forFile(file);
        final Integer value = support == null ? JavaParts.collect(metric, element, parts)
                : support.collectParts(metric, element, parts);
        if (value == null) {
            return null;
        }
        final String key = FileRowKeys.of(file, metric.getLevel()).get(element);
        return new MetricBreakdown(metric, element, key == null ? CodeExcerpt.of(element) : key, value, parts.sorted());
    }

    public @NotNull Metric metric() {
        return metric;
    }

    /// The element whose value it is; it may be gone when the code changes.
    public @NotNull SmartPsiElementPointer<PsiElement> element() {
        return element;
    }

    /// The name of the element, as the results show it: `p.Shop.total(int)`.
    public @NotNull String name() {
        return name;
    }

    /// The value of the metric: the sum of the amounts of the parts.
    public int value() {
        return value;
    }

    /// What adds up to the value, in the order of the code; none if the value is 0.
    public @NotNull List<Part> parts() {
        return parts;
    }

    /// The parts, the largest first and, among those as large, in the order of the code.
    public @NotNull List<Part> largestFirst() {
        return parts.stream().sorted(Comparator.comparingInt(Part::amount).reversed()).toList();
    }

    // The parts of an element of the file, as the walk that counts them tells them
    private static final class PartsOfFile implements PartCollector {

        private final Document document;
        private final List<Located> parts = new ArrayList<>();

        private record Located(int offset, Part part) {
        }

        PartsOfFile(PsiFile file) {
            document = file.getFileDocument();
        }

        // A method that adds nothing to its class, such as a getter to the cognitive complexity, is no part
        @Override
        public void add(@NotNull PsiElement element, @NotNull PartKind kind, int amount, int nesting) {
            if (amount == 0) {
                return;
            }
            // the name of a declaration, and not its comments or annotations; the start of anything else
            final int offset = Math.min(element.getTextOffset(), document.getTextLength());
            parts.add(new Located(offset, new Part(amount, nesting, PartTexts.reason(element, kind, amount, nesting),
                    CodeExcerpt.of(element, kind), document.getLineNumber(offset) + 1,
                    SmartPointerManager.createPointer(element))));
        }

        List<Part> sorted() {
            return parts.stream().sorted(Comparator.comparingInt(Located::offset)).map(Located::part).toList();
        }
    }
}
