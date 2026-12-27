package stau.metro.editor;

import com.intellij.codeInsight.intention.LowPriorityAction;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.codeInspection.BatchQuickFix;
import com.intellij.codeInspection.CommonProblemDescriptor;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.QuickFix;
import com.intellij.codeInspection.util.IntentionFamilyName;
import com.intellij.codeInspection.util.IntentionName;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Ref;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.AcceptanceReason;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.ProjectRowKeys;
import stau.metro.run.SmartReadAction;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.SharedFilesCheck;
import stau.metro.thresholds.Assessment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/// Accepts the value of a problem of [ThresholdInspection] as it is, with an optional reason: it writes the entry that
/// Accept... writes for the element in the results of a run of the whole project ([ProjectBaseline#accept]). The value
/// is the one the code has when the fix is applied; one that is no longer beyond a threshold is not accepted.
///
/// It changes no source file, so it is offered in a read-only one too, and its preview is a text: a preview applies
/// the fix to a copy of the file, and this one writes to the project. Several problems at once (a group of the results
/// of Inspect Code, all the ones of a file) are accepted with one reason and in one change of the acceptances.
///
/// The IDE offers it after the fix that opens the help of the metric ([ExplainMetricFix]), the one that the tooltip of
/// the problem has a link to: accepting a value hides it.
///
/// It holds no PSI: the element is found again from the one that the problem marks.
final class AcceptValueFix implements LocalQuickFix, BatchQuickFix, LowPriorityAction {

    private final Metric metric;
    private final ProfileLimits limits;
    private final String shownValue;

    /// @param limits the thresholds that the value is judged by when it is accepted
    /// @param value  the value of the problem, for the name of the fix
    AcceptValueFix(@NotNull Metric metric, @NotNull ProfileLimits limits, double value) {
        this.metric = metric;
        this.limits = limits;
        shownValue = MetricValueFormat.formatInText(metric, value);
    }

    /// Names the metric: the IDE shows as one the fixes of an element that have the same name.
    @Override
    public @NotNull @IntentionName String getName() {
        return MetroBundle.message("inspection.threshold.accept.name", metric.getDisplayName(), shownValue);
    }

    @Override
    public @NotNull @IntentionFamilyName String getFamilyName() {
        return MetroBundle.message("inspection.threshold.accept.family");
    }

    /// It asks for the reason, and writes no source file.
    @Override
    public boolean startInWriteAction() {
        return false;
    }

    @Override
    public @Nullable PsiElement getElementToMakeWritable(@NotNull PsiFile currentFile) {
        return null;
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project,
                                                         @NotNull ProblemDescriptor previewDescriptor) {
        return new IntentionPreviewInfo.Html(HtmlChunk.text(MetroBundle.message("inspection.threshold.accept.preview",
                metric.getDisplayName(), shownValue, SharedFiles.pathOf(project, ProjectBaseline.FILE_NAME))));
    }

    @Override
    public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
        accept(project, List.of(request(descriptor)));
    }

    /// @param refreshViews takes the problems out of the results of Inspect Code; `null` when they are not from there
    @Override
    public void applyFix(@NotNull Project project, CommonProblemDescriptor @NotNull [] descriptors,
                         @NotNull List<PsiElement> psiElementsToIgnore, @Nullable Runnable refreshViews) {
        final List<Request> requests = new ArrayList<>();
        for (final CommonProblemDescriptor descriptor : descriptors) {
            final QuickFix<?>[] fixes = descriptor.getFixes();
            if (fixes != null && descriptor instanceof ProblemDescriptor problem) {
                Arrays.stream(fixes).filter(AcceptValueFix.class::isInstance).findFirst()
                        .ifPresent(fix -> requests.add(((AcceptValueFix) fix).request(problem)));
            }
        }
        if (accept(project, requests) && refreshViews != null) {
            refreshViews.run();
        }
    }

    // The element of a problem is the one whose name it marks
    private Request request(ProblemDescriptor problem) {
        return new Request(metric, limits, () -> {
            final PsiElement marked = problem.getPsiElement();
            return marked == null ? null : marked.getContainingFile();
        }, (values, element) -> EditorElements.anchor(element).equals(problem.getPsiElement()));
    }

    /// The value of a metric to accept, for an element that is found again when it is accepted. The file and the
    /// element are asked for in a background thread, inside a read action.
    ///
    /// @param limits the thresholds that the value is judged by
    /// @param file   the file of the element, or `null` if it is gone
    /// @param asked  tells the element among those of the file with a value for the metric
    record Request(@NotNull Metric metric, @NotNull ProfileLimits limits, @NotNull Supplier<@Nullable PsiFile> file,
                   @NotNull BiPredicate<FileValues, PsiElement> asked) {
    }

    /// A value to accept: the one that an element has now, under its key.
    private record Found(@NotNull Metric metric, @NotNull String element, double value) {

        @NotNull Acceptance accepted(@Nullable String reason) {
            return new Acceptance(metric, element, value, reason);
        }
    }

    /// Asks for the reason and accepts the values that are beyond a threshold still. In the EDT.
    ///
    /// @return whether the values were accepted: not when the user cancels, nor when there is nothing to accept any more
    static boolean accept(@NotNull Project project, @NotNull List<Request> requests) {
        // The file may have changed since the fix was offered
        if (!ProjectBaseline.isWritable(project)) {
            Messages.showErrorDialog(project, ProjectBaseline.readOnlyText(project),
                    MetroBundle.message("baseline.accept.title"));
            return false;
        }
        PsiDocumentManager.getInstance(project).commitAllDocuments();
        final Ref<List<Found>> found = Ref.create(List.of());
        final boolean completed = ProgressManager.getInstance().runProcessWithProgressSynchronously(
                () -> found.set(SmartReadAction.compute(project, () -> valuesOf(requests))),
                MetroBundle.message("inspection.threshold.accept.progress"), true, project);
        final List<Found> values = found.get();
        if (!completed || values.isEmpty()) {
            return false;
        }
        final Acceptances current = ProjectBaseline.acceptancesOf(project);
        final String shared = AcceptanceReason.sharedBy(current,
                values.stream().map(each -> Acceptance.Key.of(each.metric(), each.element())).toList());
        final String element = values.getFirst().element();
        final String reason = values.stream().allMatch(each -> each.element().equals(element))
                ? AcceptanceReason.ask(project, element,
                        values.stream().map(each -> AcceptanceReason.nameOf(each.metric(), each.value())).toList(),
                        shared)
                : AcceptanceReason.askForSeveral(project, values.size(), shared);
        if (reason == null) {
            return false;
        }
        ProjectBaseline.getInstance(project).accept(values.stream().map(each -> each.accepted(reason)).toList());
        SharedFilesCheck.getInstance(project).written(ProjectBaseline.FILE_NAME);
        return true;
    }

    private static List<Found> valuesOf(List<Request> requests) {
        final List<Found> values = new ArrayList<>();
        for (final Request request : requests) {
            ProgressManager.checkCanceled();
            final PsiFile file = request.file().get();
            if (file != null) {
                final Found value = valueOf(file, request);
                if (value != null) {
                    values.add(value);
                }
            }
        }
        return values;
    }

    private static @Nullable Found valueOf(PsiFile file, Request request) {
        final Metric metric = request.metric();
        final FileValues values = FileValues.of(file);
        final Map<PsiElement, Double> byElement = Objects.requireNonNull(values.of(List.of(metric)).get(metric));
        for (final Map.Entry<PsiElement, Double> entry : byElement.entrySet()) {
            final PsiElement element = entry.getKey();
            final Assessment assessment = request.limits().assess(metric, entry.getValue());
            if (!assessment.severity().isProblem() || !request.asked().test(values, element)) {
                continue;
            }
            final String plain = values.keyOf(metric.getLevel(), element);
            return plain == null ? null : new Found(metric,
                    ProjectRowKeys.of(file, metric.getLevel(), element, plain), entry.getValue());
        }
        return null;
    }
}
