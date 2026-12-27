package stau.metro.editor;

import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.codeInspection.options.OptDropdown;
import com.intellij.codeInspection.options.OptPane;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.profile.codeInspection.InspectionProjectProfileManager;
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
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.newcode.NewCode;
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

/// Stau Metro: value beyond a threshold. Reports each value of a [LocalMetrics] metric that goes beyond a threshold of
/// a profile, on the name of its method, class or interface, so that it shows in the Problems tool window and in
/// Code | Inspect Code. The metrics checked are the local ones that the profile enables and that have a threshold in
/// it. One problem per crossing, whose description says the level of the threshold: a weak warning beyond a warning
/// threshold, unless the options say otherwise, and at the severity of the inspection beyond an error one.
///
/// A value that the project accepted ([EditorAcceptances]) is not reported, unless the options ask for it, until it
/// gets worse than accepted; the others can be accepted with a quick fix ([AcceptValueFix]). In the editor another one
/// opens the help of the metric ([ExplainMetricFix]) and, for a metric that is told in parts, the first one shows what
/// adds up to the value ([ShowBreakdownFix]). The last one copies a prompt for an AI assistant ([CopyPromptFix]).
///
/// Registered once, without a language: it is available for any file the editor measures
/// ([EditorElements#measures]), Kotlin included when its support is loaded. A problem is suppressed with the mechanism
/// of the language, under [#SHORT_NAME].
public final class ThresholdInspection extends LocalInspectionTool {

    /// The short name of the inspection, as in `plugin.xml` and in suppressions.
    public static final @NonNls String SHORT_NAME = "StauMetroThreshold";

    private static final @NonNls String DESCRIPTION = "/inspectionDescriptions/" + SHORT_NAME + ".html";
    private static final @NonNls String SPANISH_DESCRIPTION = "/inspectionDescriptions/" + SHORT_NAME + "_es.html";

    // How many characters of the name of a profile its option shows
    private static final int MAX_PROFILE_NAME = 36;

    /// The profile whose thresholds are checked, as a key of [ProfileLimits]: by default the last used one.
    public String profile = ProfileLimits.LAST_USED;

    /// Whether only the error thresholds are checked, not the warning ones.
    public boolean onlyErrors = false;

    /// Whether a value beyond a warning threshold is a weak warning, so that one beyond an error threshold stands out;
    /// if not, both have the severity of the inspection.
    public boolean weakWarnings = true;

    /// Whether the values that the project accepted are reported too, marked as accepted.
    public boolean reportAccepted = false;

    /// The key of the profile that the inspection checks the file with ([#profile]), in the current inspection profile
    /// of its project; also while the inspection is switched off there, as the hints judge with it too.
    static @NotNull @NonNls String profileKey(@NotNull PsiFile file) {
        return InspectionProjectProfileManager.getInstance(file.getProject()).getCurrentProfile()
                .getUnwrappedTool(SHORT_NAME, file) instanceof ThresholdInspection inspection
                ? inspection.profile : ProfileLimits.LAST_USED;
    }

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
        // With the severity No Highlighting nothing is shown, weak or not
        final ProblemHighlightType warningType =
                weakWarnings && !InspectionProjectProfileManager.isInformationLevel(SHORT_NAME, file)
                        ? ProblemHighlightType.WEAK_WARNING : ProblemHighlightType.GENERIC_ERROR_OR_WARNING;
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
                if (found != null && (!isOnTheFly || NewCode.shows(element))) {
                    for (final Problem problem : found) {
                        holder.registerProblem(element, problem.description(), problem.severity() == Severity.ERROR
                                ? ProblemHighlightType.GENERIC_ERROR_OR_WARNING : warningType,
                                fixes(problem, limits, isOnTheFly, canAccept));
                    }
                }
            }
        };
    }

    // The tooltip of the problem offers the first one with a link
    private static LocalQuickFix[] fixes(Problem problem, ProfileLimits limits, boolean isOnTheFly, boolean canAccept) {
        final Metric metric = problem.metric();
        return LocalQuickFix.notNullElements(
                isOnTheFly && MetricBreakdown.supports(metric) ? new ShowBreakdownFix(metric, limits) : null,
                isOnTheFly ? new ExplainMetricFix(metric, limits) : null,
                canAccept && !problem.accepted() ? new AcceptValueFix(metric, limits, problem.value()) : null,
                isOnTheFly ? new CopyPromptFix(metric.getLevel()) : null);
    }

    // Whether the acceptances of the project can change; while its file is not read, as if they could: the fix asks
    // again when it is applied
    private static boolean canAccept(Project project, boolean mayWait) {
        return ProjectBaseline.isAvailable(project)
                && (!mayWait && !ProjectBaseline.isRead(project) || ProjectBaseline.isWritable(project));
    }

    /// A value of the file beyond a threshold.
    ///
    /// @param severity the level of the threshold
    /// @param accepted whether an acceptance covers it
    record Problem(@NotNull Metric metric, double value, @NotNull Severity severity,
                   @NotNull @Nls String description, boolean accepted) {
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
                if (!FileValues.isDeclared(value.getKey())) {
                    continue;
                }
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
                            .add(new Problem(metric, value.getValue(), severity, EditorTexts.problem(metric,
                                    value.getValue(), assessment.crossed(), severity, initialization, acceptance,
                                    accepted), accepted));
                }
            }
        }
        return problems;
    }

    /// The profile, among the last used one and every profile there is, whether only errors count, whether the warnings
    /// are weak and whether the accepted values are reported. A profile chosen before and gone since stays in the list
    /// under its key, so that opening the options does not change the choice.
    @Override
    public @NotNull OptPane getOptionsPane() {
        final List<OptDropdown.Option> options = new ArrayList<>();
        options.add(OptPane.option(ProfileLimits.LAST_USED, lastUsedLabel()));
        for (final MetricsProfile each : MetricsProfileRepository.getInstance().getProfiles()) {
            options.add(OptPane.option(ProfileLimits.keyOf(each), shown(each)));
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
                            shown(each) + "  " + MetroBundle.message("profile.kind.project")));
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
                OptPane.checkbox("weakWarnings",
                        MetroBundle.message("inspection.threshold.option.weak-warnings")),
                OptPane.checkbox("reportAccepted",
                        MetroBundle.message("inspection.threshold.option.report-accepted")));
    }

    // The list is as wide as its longest option, and a wider one than the pane has its arrow out of view: it looks like a
    // text field then
    private static @NotNull String shown(@NotNull MetricsProfile profile) {
        return StringUtil.shortenTextWithEllipsis(profile.getName(), MAX_PROFILE_NAME, 0);
    }

    // The profile last selected in Calculate Metrics, by its name, or by that of the one used in its place if it is
    // another
    private static @NotNull @Nls String lastUsedLabel() {
        final MetricsProfile selected = MetricsProfileRepository.getInstance().getSelectedProfile();
        final MetricsProfile used = ProfileLimits.find(ProfileLimits.LAST_USED);
        if (selected == null || used == null) {
            return MetroBundle.message("inspection.threshold.option.last-used.none");
        }
        return used == selected
                ? MetroBundle.message("inspection.threshold.option.last-used", shown(selected))
                : MetroBundle.message("inspection.threshold.option.last-used.replaced", shown(used));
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
