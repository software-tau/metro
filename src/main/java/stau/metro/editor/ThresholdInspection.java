package stau.metro.editor;

import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.codeInspection.options.OptDropdown;
import com.intellij.codeInspection.options.OptPane;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Severity;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Stau Metro: threshold exceeded. Reports each value of a [LocalMetrics] metric that goes beyond a threshold of a
/// profile, on the name of its method, class or interface, so that it shows in the Problems tool window and in
/// Code | Inspect Code. The metrics checked are the local ones that the profile enables and that have a threshold in
/// it. One problem per crossing, at the severity of the inspection; the description says the level of the threshold.
///
/// A value that the project accepted ([EditorAcceptances]) is not reported, unless the options ask for it, until it
/// gets worse than accepted; the others can be accepted with a quick fix ([AcceptValueFix]).
///
/// Registered once, without a language: it is available for any file the editor measures
/// ([EditorElements#measures]), Kotlin included when its support is loaded. A problem is suppressed with the mechanism
/// of the language, under [#SHORT_NAME].
public final class ThresholdInspection extends LocalInspectionTool {

    /// The short name of the inspection, as in `plugin.xml` and in suppressions.
    public static final @NonNls String SHORT_NAME = "StauMetroThreshold";

    private static final @NonNls String DESCRIPTION = "/inspectionDescriptions/" + SHORT_NAME + ".html";
    private static final @NonNls String SPANISH_DESCRIPTION = "/inspectionDescriptions/" + SHORT_NAME + "_es.html";

    /// The profile whose thresholds are checked, as a key of [ProfileLimits]: by default the last used one.
    public String profile = ProfileLimits.LAST_USED;

    /// Whether only the error thresholds are checked, not the warning ones.
    public boolean onlyErrors = false;

    /// Whether the values that the project accepted are reported too, marked as accepted.
    public boolean reportAccepted = false;

    @Override
    public @NotNull @NonNls String getShortName() {
        return SHORT_NAME;
    }

    @Override
    public boolean isAvailableForFile(@NotNull PsiFile file) {
        return EditorElements.measures(file);
    }

    @Override
    public @NotNull PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        final PsiFile file = holder.getFile();
        if (!EditorElements.measures(file)) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        final ProfileLimits limits = ProfileLimits.of(profile, file.getProject());
        final List<Metric> metrics = limits.enabledLocalMetricsWithLimits();
        if (metrics.isEmpty()) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        final boolean errorsOnly = onlyErrors;
        final boolean acceptedToo = reportAccepted;
        // In batch there is no second pass to take acceptances that were not read yet
        final EditorAcceptances acceptances = EditorAcceptances.of(file, !isOnTheFly);
        final boolean canAccept = canAccept(file.getProject(), !isOnTheFly);
        return new PsiElementVisitor() {

            // the problems of the file by the element they mark, found when the first element is visited
            private @Nullable Map<PsiElement, List<Problem>> problems = null;

            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (problems == null) {
                    problems = problems(file, metrics, limits, errorsOnly, acceptances, acceptedToo);
                }
                final List<Problem> found = problems.get(element);
                if (found != null) {
                    for (final Problem problem : found) {
                        if (canAccept && !problem.accepted()) {
                            holder.registerProblem(element, problem.description(),
                                    new AcceptValueFix(problem.metric(), limits, problem.value()));
                        } else {
                            holder.registerProblem(element, problem.description());
                        }
                    }
                }
            }
        };
    }

    // Whether the acceptances of the project can change; while its file is not read, as if they could: the fix asks
    // again when it is applied
    private static boolean canAccept(Project project, boolean mayWait) {
        return ProjectBaseline.isAvailable(project)
                && (!mayWait && !ProjectBaseline.isRead(project) || ProjectBaseline.isWritable(project));
    }

    /// A value of the file beyond a threshold.
    ///
    /// @param accepted whether an acceptance covers it
    record Problem(@NotNull Metric metric, double value, @NotNull @Nls String description, boolean accepted) {
    }

    /// The problems of the file, by the element each one marks ([EditorElements#anchor]): one per value of the metrics
    /// beyond an error threshold, or beyond a warning one unless only errors count, in the order of the metrics. A value
    /// of a method metric on a class is that of the initialization of the class, and its description says so. So does
    /// that of a value that is accepted, or that is worse than the one accepted.
    ///
    /// @param acceptedToo whether the values that an acceptance covers are problems too
    static @NotNull Map<PsiElement, List<Problem>> problems(@NotNull PsiFile file, @NotNull List<Metric> metrics,
                                                            @NotNull ProfileLimits limits, boolean onlyErrors,
                                                            @NotNull EditorAcceptances acceptances,
                                                            boolean acceptedToo) {
        final Map<PsiElement, List<Problem>> problems = new HashMap<>();
        final Map<Metric, Map<PsiElement, Double>> values = FileValues.of(file).of(metrics);
        final LanguageSupport support = LanguageSupport.forFile(file);
        for (final Metric metric : metrics) {
            for (final Map.Entry<PsiElement, Double> value : values.get(metric).entrySet()) {
                ProgressManager.checkCanceled();
                final Assessment assessment = limits.assess(metric, value.getValue());
                final Severity severity = assessment.severity();
                if (assessment.crossed() != null
                        && (severity == Severity.ERROR || severity == Severity.WARNING && !onlyErrors)) {
                    final Acceptance acceptance = acceptances.find(metric, value.getKey(), value.getValue(),
                            assessment.crossed());
                    final boolean accepted = acceptance != null
                            && Acceptances.covers(acceptance, value.getValue(), assessment.crossed());
                    if (accepted && !acceptedToo) {
                        continue;
                    }
                    // A method value on a class is that of its initialization (the <init> row of a Kotlin class)
                    final boolean initialization = metric.getLevel() == MetricLevel.METHOD
                            && EditorElements.isClass(value.getKey(), support);
                    problems.computeIfAbsent(EditorElements.anchor(value.getKey()), anchor -> new ArrayList<>())
                            .add(new Problem(metric, value.getValue(), EditorTexts.problem(metric, value.getValue(),
                                    assessment.crossed(), severity, initialization, acceptance, accepted), accepted));
                }
            }
        }
        return problems;
    }

    /// The profile, among the last used one and every profile there is, whether only errors count and whether the
    /// accepted values are reported. A profile chosen before and gone since stays in the list under its key, so that
    /// opening the options does not change the choice.
    @Override
    public @NotNull OptPane getOptionsPane() {
        final List<OptDropdown.Option> options = new ArrayList<>();
        options.add(OptPane.option(ProfileLimits.LAST_USED,
                MetroBundle.message("inspection.threshold.option.last-used")));
        for (final MetricsProfile each : MetricsProfileRepository.getInstance().getProfiles()) {
            options.add(OptPane.option(ProfileLimits.keyOf(each), each.getName()));
        }
        // The options pane does not know its project: the project profiles of the open projects, each name once. A
        // file of a project without that profile uses the last used one
        for (final Project open : ProjectManager.getInstance().getOpenProjects()) {
            if (!ProjectProfiles.isAvailable(open)) {
                continue;
            }
            for (final MetricsProfile each : ProjectProfiles.getInstance(open).getProfiles()) {
                final String key = ProfileLimits.keyOf(each);
                if (options.stream().noneMatch(option -> option.key().equals(key))) {
                    options.add(OptPane.option(key,
                            each.getName() + "  " + MetroBundle.message("profile.kind.project")));
                }
            }
        }
        if (options.stream().noneMatch(option -> option.key().equals(profile))) {
            options.add(OptPane.option(profile, profile));
        }
        return OptPane.pane(
                OptPane.dropdown("profile", MetroBundle.message("inspection.threshold.option.profile"),
                        options.toArray(new OptDropdown.Option[0])),
                OptPane.checkbox("onlyErrors", MetroBundle.message("inspection.threshold.option.only-errors")),
                OptPane.checkbox("reportAccepted",
                        MetroBundle.message("inspection.threshold.option.report-accepted")));
    }

    /// The description in the language of the plugin, which may differ from the one of the IDE (`plugin.xml` has
    /// `hasStaticDescription`).
    @Override
    public @Nullable String getStaticDescription() {
        final String path = StauLocale.SPANISH.equals(StauLocale.current()) ? SPANISH_DESCRIPTION : DESCRIPTION;
        try (InputStream in = ThresholdInspection.class.getResourceAsStream(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
