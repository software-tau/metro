package stau.metro.editor;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiNameIdentifierOwner;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.RowKeys;
import stau.metro.thresholds.Assessment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/// The elements of a file with the values that its code has now, for the windows that show them beside the editor. They
/// are the values of the hints and of the inspection ([FileValues], which computes each once for the three), judged
/// with the thresholds of the profile of the inspection ([ProfileLimits#ofInspection]) and with the values that the
/// project accepted ([EditorAcceptances]): the three never disagree.
///
/// A snapshot of one version of the file: it can be read from any thread, and holds no PSI. The version may be a copy
/// in memory with another text; what it opens, accepts and looks for is always in the file that it is a copy of.
public final class FileMetrics {

    private static final List<MetricLevel> LEVELS =
            List.of(MetricLevel.CLASS, MetricLevel.INTERFACE, MetricLevel.METHOD);

    private final SmartPsiElementPointer<PsiFile> file;
    private final ProfileLimits limits;
    private final boolean judged;
    private final List<MeasuredElement> elements;
    private final Set<Metric> failed;

    private FileMetrics(@NotNull PsiFile file, @NotNull ProfileLimits limits, boolean judged,
                        @NotNull Collector collector) {
        this(SmartPointerManager.createPointer(file.getOriginalFile()), limits, judged, collector.collect(),
                collector.failed());
    }

    private FileMetrics(@NotNull SmartPsiElementPointer<PsiFile> file, @NotNull ProfileLimits limits, boolean judged,
                        @NotNull List<MeasuredElement> elements, @NotNull Set<Metric> failed) {
        this.file = file;
        this.limits = limits;
        this.judged = judged;
        this.elements = List.copyOf(elements);
        this.failed = failed;
    }

    /// Whether the editor measures the file ([EditorElements#measures]). Inside a read action.
    public static boolean measures(@NotNull PsiFile file) {
        return EditorElements.measures(file);
    }

    /// The elements of the current version of the file. Inside a read action, in a background thread and with the IDE
    /// out of dumb mode; the acceptances of the project should have been read before ([ProjectBaseline#isRead]), or
    /// this reads them from disk.
    ///
    /// @param everyMetric whether to have, besides the metrics that the profile judges, a value for each of the other
    ///                    metrics that the editor computes; they come always when the profile judges none
    public static @NotNull FileMetrics of(@NotNull PsiFile file, boolean everyMetric) {
        final ProfileLimits limits = ProfileLimits.ofInspection(file);
        final List<Metric> judged = limits.enabledLocalMetricsWithLimits();
        final Set<Metric> metrics = new LinkedHashSet<>(judged);
        if (everyMetric || judged.isEmpty()) {
            LocalMetrics.IDS.stream().map(MetricsProfileRepository.getInstance()::getMetric).filter(Objects::nonNull)
                    .forEach(metrics::add);
        }
        return new FileMetrics(file, limits, !judged.isEmpty(),
                new Collector(file, limits, Set.copyOf(judged), metrics));
    }

    /// As [#of(PsiFile, boolean)], with only some of the metrics that the profile judges.
    ///
    /// @param which the metrics to have
    public static @NotNull FileMetrics judged(@NotNull PsiFile file, @NotNull Predicate<Metric> which) {
        final ProfileLimits limits = ProfileLimits.ofInspection(file);
        final Set<Metric> judged = new LinkedHashSet<>(limits.enabledLocalMetricsWithLimits());
        final boolean some = !judged.isEmpty();
        judged.removeIf(which.negate());
        return new FileMetrics(file, limits, some, new Collector(file, limits, judged, judged));
    }

    /// The same version of the file with only some of its elements.
    public @NotNull FileMetrics only(@NotNull Predicate<MeasuredElement> which) {
        return new FileMetrics(file, limits, judged, elements.stream().filter(which).toList(), failed);
    }

    /// The metrics whose computation failed for this version of the file, so that no element has a value for them. The
    /// log says why.
    public @NotNull Set<Metric> failedMetrics() {
        return failed;
    }

    /// The metrics that the editor computes and the profile judges.
    public @NotNull List<Metric> judgedMetrics() {
        return limits.enabledLocalMetricsWithLimits();
    }

    /// The elements, in the order of the code.
    public @NotNull List<MeasuredElement> elements() {
        return elements;
    }

    /// Whether the profile judges some metric that the editor computes. If it does not, there is nothing beyond a
    /// threshold because there is no threshold.
    public boolean hasThresholds() {
        return judged;
    }

    /// The name of the profile whose thresholds judge the file, or `null` if there is none.
    public @Nullable @Nls String profileName() {
        return limits.profileName();
    }

    /// Opens the help of the metric with the value that the element has now ([MetricExplanation]). In the EDT.
    public void explain(@NotNull MeasuredElement element, @NotNull Metric metric) {
        final PsiFile current = file.getElement();
        if (current != null) {
            MetricExplanation.open(file.getProject(), current, metric, limits,
                    each -> isKeyOf(element, FileValues.of(current), each));
        }
    }

    /// Opens, by the point, what adds up to the value that the element has now for the metric, and the help of a metric
    /// that is not told in parts ([MetricExplanation]). What adds up says so when the value is no longer the one given,
    /// that of the code when it was measured. In the EDT.
    public void openValue(@NotNull MeasuredElement element, @NotNull LiveValue value, @NotNull RelativePoint where) {
        final PsiFile current = file.getElement();
        if (current != null) {
            MetricExplanation.openValue(file.getProject(), current, value.metric(), limits,
                    each -> isKeyOf(element, FileValues.of(current), each), value.value(), where);
        }
    }

    /// Where the name of the element is in the file as it is now, or -1 if it is no longer there. Inside a read action and
    /// in a background thread.
    public int offsetOf(@NotNull MeasuredElement element) {
        final PsiFile current = file.getElement();
        if (current != null) {
            for (final Map.Entry<PsiElement, String> row
                    : FileValues.of(current).keys(element.level()).entrySet()) {
                if (element.key().equals(row.getValue())) {
                    return offsetOf(row.getKey());
                }
            }
        }
        return -1;
    }

    // The class of a file has no name in it: its place is the beginning
    private static int offsetOf(PsiElement element) {
        return element instanceof PsiFile ? 0 : EditorElements.anchor(element).getTextRange().getStartOffset();
    }

    /// Whether the project can accept values here. In any thread; the first who asks reads its file.
    public static boolean canAccept(@NotNull Project project) {
        return ProjectBaseline.isWritable(project);
    }

    /// Accepts the values of the metrics that the element has now, beyond a threshold, after asking for the reason, as
    /// the quick fix of the inspection does ([AcceptValueFix]). In the EDT.
    public void accept(@NotNull MeasuredElement element, @NotNull Collection<Metric> metrics) {
        AcceptValueFix.accept(file.getProject(), metrics.stream().map(metric -> new AcceptValueFix.Request(metric,
                limits, file::getElement, (values, each) -> isKeyOf(element, values, each))).toList());
    }

    /// Takes away what the project accepted of the values, which are reported again. In the EDT.
    public void removeAcceptances(@NotNull Collection<LiveValue> values) {
        ProjectBaseline.getInstance(file.getProject()).remove(values.stream().map(LiveValue::acceptance)
                .filter(Objects::nonNull).map(Acceptance::key).toList());
    }

    /// Copies a prompt that asks an AI assistant to improve the element, with the values beyond a threshold that it has
    /// now ([EditorPrompt]). In the EDT.
    ///
    /// @param where the place of the confirmation
    public void copyPrompt(@NotNull MeasuredElement element, @NotNull Supplier<@Nullable RelativePoint> where) {
        EditorPrompt.copy(file.getProject(), file::getElement, element::isSameAs, where);
    }

    private static boolean isKeyOf(MeasuredElement element, FileValues values, PsiElement each) {
        return element.key().equals(values.keyOf(element.level(), each));
    }

    /// Puts the elements of a file and their values together.
    private static final class Collector {

        private final FileValues values;
        private final EditorAcceptances acceptances;
        private final @Nullable LanguageSupport support;
        private final ProfileLimits limits;
        private final Set<Metric> judged;
        private final Map<Metric, Map<PsiElement, Double>> byMetric;
        // the classes and interfaces already collected, for the elements inside them
        private final Map<PsiElement, MeasuredElement> types = new HashMap<>();

        Collector(PsiFile file, ProfileLimits limits, Set<Metric> judged, Set<Metric> metrics) {
            values = FileValues.of(file);
            acceptances = EditorAcceptances.of(file, true);
            support = LanguageSupport.forFile(file);
            this.limits = limits;
            this.judged = judged;
            byMetric = values.of(metrics);
        }

        /// A row of the file, before its values are looked up. A class goes before its initialization, whose element
        /// is the class too, and the class of the file before everything in it.
        private record Row(MetricLevel level, PsiElement element, String key, int start) {
        }

        Set<Metric> failed() {
            return byMetric.keySet().stream().filter(metric -> !values.isComputed(metric))
                    .collect(Collectors.toUnmodifiableSet());
        }

        List<MeasuredElement> collect() {
            final List<Row> rows = new ArrayList<>();
            for (final MetricLevel level : LEVELS) {
                values.keys(level).forEach((element, key) -> {
                    if (key != null) {
                        rows.add(new Row(level, element, key, element.getTextRange().getStartOffset()));
                    }
                });
            }
            rows.sort(Comparator.comparing((Row row) -> !(row.element() instanceof PsiFile))
                    .thenComparingInt(Row::start));
            final List<MeasuredElement> elements = new ArrayList<>(rows.size());
            for (final Row row : rows) {
                ProgressManager.checkCanceled();
                final MeasuredElement element = measured(row);
                elements.add(element);
                if (row.level() != MetricLevel.METHOD) {
                    types.put(row.element(), element);
                }
            }
            return elements;
        }

        private MeasuredElement measured(Row row) {
            final PsiElement element = row.element();
            if (element instanceof PsiFile file) {
                // the icon of its type: the one of the file is that of its class when it has only one
                return new MeasuredElement(row.level(), row.key(), nameOf(row.key(), null), false, true, null,
                        file.getFileType().getIcon(), offsetOf(file), file.getTextRange(), codeOf(file), valuesOf(row));
            }
            final boolean initialization =
                    row.level() == MetricLevel.METHOD && EditorElements.isClass(element, support);
            final MeasuredElement owner = ownerOf(initialization ? element : element.getParent());
            return new MeasuredElement(row.level(), row.key(),
                    initialization ? MetroBundle.message("file.element.initialization") : nameOf(row.key(), owner),
                    initialization, false, owner, element.getIcon(0), offsetOf(element), element.getTextRange(),
                    List.of(element.getTextRange()), valuesOf(row));
        }

        // What the file declares at its top, but for the classes, which have rows of their own; in a script, its body
        private List<TextRange> codeOf(PsiFile file) {
            final List<TextRange> code = new ArrayList<>();
            for (final PsiElement child : file.getChildren()) {
                if (child instanceof PsiNameIdentifierOwner && !EditorElements.isClass(child, support)) {
                    code.add(child.getTextRange());
                }
            }
            return code.isEmpty() ? List.of(file.getTextRange()) : List.copyOf(code);
        }

        // The innermost class or interface with a row that the element is in, or that it is
        private @Nullable MeasuredElement ownerOf(PsiElement element) {
            for (PsiElement each = element; each != null && !(each instanceof PsiFile); each = each.getParent()) {
                final MeasuredElement type = types.get(each);
                if (type != null) {
                    return type;
                }
            }
            return null;
        }

        // The key without that of its owner, or else without its package and the class that Java sees in the file
        private static String nameOf(String key, @Nullable MeasuredElement owner) {
            final String plain = RowKeys.plain(key);
            if (owner != null && plain.startsWith(RowKeys.plain(owner.key()))) {
                return HotSpotGroups.nameIn(key, owner.key());
            }
            final int parameters = plain.indexOf('(');
            return plain.substring(plain.lastIndexOf('.', parameters < 0 ? plain.length() : parameters) + 1);
        }

        private List<LiveValue> valuesOf(Row row) {
            final List<LiveValue> found = new ArrayList<>();
            byMetric.forEach((metric, ofMetric) -> {
                final Double value = metric.getLevel() == row.level() ? ofMetric.get(row.element()) : null;
                if (value != null) {
                    found.add(judged.contains(metric) ? judgedValue(metric, row.element(), value)
                            : new LiveValue(metric, value, Assessment.NONE, null, false));
                }
            });
            return List.copyOf(found);
        }

        private LiveValue judgedValue(Metric metric, PsiElement element, double value) {
            final Assessment assessment = limits.assess(metric, value);
            final Acceptance acceptance = assessment.crossed() == null ? null
                    : acceptances.find(metric, element, value, assessment.crossed());
            return new LiveValue(metric, value, assessment, acceptance, acceptance != null
                    && Acceptances.covers(acceptance, value, assessment.crossed()));
        }
    }
}
