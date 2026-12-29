package stau.metro.breakdown;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.ClassResponse;
import stau.metro.core.LanguageSupport;
import stau.metro.core.MethodGroup;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassGroups;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.dependency.DependencyCouplings.Coupling;
import stau.metro.run.FileRowKeys;

import java.util.List;
import java.util.function.Supplier;

/// What the value of a metric of the relations of a class counts, in groups: the methods that are not linked to each
/// other (LCOM), the methods that the class declares and calls (RFC) and the classes that it is coupled to (CBO).
///
/// The groups are found by the computation that a run does, so they are always what the value counts. Those of the first
/// two are read from the code of the class as it is now; those of the coupling need the code of the whole project, so
/// they are the ones that a run kept.
///
/// @param summary what the groups are, in a sentence; `null` if they say it themselves
/// @param rows    the groups
public record MetricGroups(@NotNull Metric metric, @NotNull SmartPsiElementPointer<PsiElement> element,
                           @NotNull String name, int value, @Nullable @Nls String summary,
                           @NotNull List<Row> rows) implements ValueDetail {

    /// The metrics whose groups are read from the code of the class.
    static final List<Metric> METRICS =
            List.of(ClassMetrics.LACK_OF_COHESION_OF_METHODS, ClassMetrics.RESPONSE_FOR_CLASS);

    /// A group, or something in it.
    ///
    /// @param amount how much of the value it is, with all that is below it; 0 for what only shows where something is
    /// @param text   its name, or its code
    /// @param note   what else there is to know, less important than the name; empty for nothing
    /// @param place  where it is, for a row without others below; `null` if it goes nowhere
    /// @param rows   what is below it
    /// @param later  finds what is below it when it is asked for, for what takes long to find; `null` if it is in `rows`.
    ///               To be called inside a read action, off the EDT
    public record Row(int amount, @NotNull @Nls String text, @NotNull @Nls String note, @Nullable CodeLine place,
               @NotNull List<Row> rows, @Nullable Supplier<List<Row>> later) {

        /// A row that goes to its place.
        static @NotNull Row of(int amount, @NotNull @Nls String text, @NotNull @Nls String note,
                               @NotNull CodeLine place) {
            return new Row(amount, text, note, place, List.of(), null);
        }

        /// A row with others below, which adds what they do.
        static @NotNull Row of(@NotNull @Nls String text, @NotNull @Nls String note, @NotNull List<Row> rows) {
            return new Row(rows.stream().mapToInt(Row::amount).sum(), text, note, null, List.copyOf(rows), null);
        }

        /// A line of code.
        static @NotNull Row of(@NotNull CodeLine line) {
            return of(0, line.code(), "", line);
        }
    }

    static boolean supports(@NotNull Metric metric) {
        return METRICS.stream().anyMatch(supported -> supported.getId().equals(metric.getId()));
    }

    /// The groups of the value of the metric for the class that has the row; the file, for the file class of Kotlin. To be
    /// called as [ValueDetail#of].
    static @Nullable MetricGroups of(@NotNull Metric metric, @NotNull PsiElement element) {
        final PsiFile file = supports(metric) ? element.getContainingFile() : null;
        if (file == null) {
            return null;
        }
        final LanguageSupport support = file instanceof PsiJavaFile ? null : LanguageSupport.forFile(file);
        if (metric.getId().equals(ClassMetrics.RESPONSE_FOR_CLASS.getId())) {
            final ClassResponse response = support != null ? support.response(element)
                    : element instanceof PsiClass aClass ? ClassGroups.response(aClass) : null;
            return response == null ? null : of(metric, element, response.size(), new GroupRows(element).of(response));
        }
        final List<MethodGroup> groups = support != null ? support.methodGroups(element)
                : element instanceof PsiClass aClass ? ClassGroups.linkedMethods(aClass) : null;
        return groups == null ? null : of(metric, element, groups.size(), new GroupRows(element).of(groups));
    }

    /// The classes that a class is coupled to, as a run found them. To be called inside a read action.
    ///
    /// @param element the class that has the row
    static @NotNull MetricGroups ofCoupling(@NotNull Metric metric, @NotNull PsiElement element,
                                            @NotNull Coupling coupling) {
        return of(metric, element, coupling.size(), new GroupRows(element).of(coupling));
    }

    private static MetricGroups of(Metric metric, PsiElement element, int value, GroupRows.Told told) {
        return new MetricGroups(metric, SmartPointerManager.createPointer(element), nameOf(element, metric), value,
                told.summary(), told.rows());
    }

    private static String nameOf(PsiElement element, Metric metric) {
        final String key = FileRowKeys.of(element.getContainingFile(), metric.getLevel()).get(element);
        return key == null ? CodeExcerpt.of(element) : key;
    }
}
