package stau.metro.editor;

import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.BreakdownPopup;
import stau.metro.breakdown.BreakdownRequest;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.core.Metric;
import stau.metro.help.RowContext;
import stau.metro.ui.help.ExplanationDialog;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/// Opens what explains a value of the editor: what adds up to it ([BreakdownPopup]) or, for a metric that is not told in
/// parts, its help.
///
/// It opens the help of a metric ([ExplanationDialog]) as the results do: with the element it was asked
/// from, the value that the code has now and the thresholds of the profile that the editor judges the file with.
///
/// The element and its value are read in the background, as the Kotlin Analysis API refuses the EDT, and the window
/// opens once they are known. It opens without them if the element has no value for the metric any more, or while the
/// IDE is indexing: the metric can still be read about.
final class MetricExplanation {

    private MetricExplanation() {
    }

    /// Opens, by the point, what adds up to the value of the metric for one element of the file, and the help of the
    /// metric if it is not told in parts; to be called in the EDT.
    ///
    /// @param limits the thresholds that the editor judges the file with
    /// @param asked  tells the element from among those with a value for the metric, as for [#open]
    /// @param shown  the value where it is asked from, if it may not be that of the code now ([BreakdownRequest#showing])
    static void openValue(@NotNull Project project, @NotNull PsiFile file, @NotNull Metric metric,
                          @NotNull ProfileLimits limits, @NotNull Predicate<? super PsiElement> asked,
                          @Nullable Double shown, @NotNull RelativePoint where) {
        if (!MetricBreakdown.supports(metric)) {
            open(project, file, metric, limits, asked);
            return;
        }
        BreakdownPopup.show(project, BreakdownRequest.of(project, metric, () -> elementOf(file, metric, asked),
                limits::instance).showing(shown), where);
    }

    private static @Nullable PsiElement elementOf(PsiFile file, Metric metric, Predicate<? super PsiElement> asked) {
        return file.isValid()
                ? valuesOf(file, metric).keySet().stream().filter(asked).findFirst().orElse(null) : null;
    }

    private static Map<PsiElement, Double> valuesOf(PsiFile file, Metric metric) {
        return Objects.requireNonNull(FileValues.of(file).of(List.of(metric)).get(metric));
    }

    /// Opens the help of the metric for one element of the file; to be called in the EDT.
    ///
    /// @param limits the thresholds that the editor judges the file with
    /// @param asked  tells the element the help is asked from among those with a value for the metric; called in a
    ///               background thread, inside a read action
    static void open(@NotNull Project project, @NotNull PsiFile file, @NotNull Metric metric,
                     @NotNull ProfileLimits limits, @NotNull Predicate<? super PsiElement> asked) {
        ReadAction.nonBlocking(() -> rowOf(file, metric, limits, asked))
                // it expires with the project too
                .withDocumentsCommitted(project)
                // a second click before the window opens does not open another
                .coalesceBy(MetricExplanation.class, project)
                .finishOnUiThread(ModalityState.defaultModalityState(), row ->
                        new ExplanationDialog(project).show(limits.instance(metric), row, limits::instance))
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    private static @Nullable RowContext rowOf(PsiFile file, Metric metric, ProfileLimits limits,
                                              Predicate<? super PsiElement> asked) {
        if (!file.isValid() || DumbService.isDumb(file.getProject())) {
            return null;
        }
        for (final Map.Entry<PsiElement, Double> entry : valuesOf(file, metric).entrySet()) {
            if (asked.test(entry.getKey())) {
                final String key = FileValues.of(file).keyOf(metric.getLevel(), entry.getKey());
                return key == null ? null : RowContext.of(limits.instance(metric), key, entry.getValue());
            }
        }
        return null;
    }
}
