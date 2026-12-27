package stau.metro.editor;

import com.intellij.codeInsight.hint.HintManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileSystemItem;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.BreakdownPopup;
import stau.metro.breakdown.BreakdownRequest;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;

import java.util.ArrayList;
import java.util.List;

/// Show What Adds Up: for the keyboard, what a click on a value of a hint does ([HintMouseListener]), also if the hints
/// are off. It asks which metric of the method at the caret, or of the class if the caret is outside its methods, among
/// those that are told in parts, with their values.
public final class ShowBreakdownAction extends DumbAwareAction implements TooltipDescriptionProvider {

    public ShowBreakdownAction() {
        super(MetroBundle.messagePointer("action.StauMetro.ShowWhatAddsUp.text"),
                MetroBundle.messagePointer("action.StauMetro.ShowWhatAddsUp.description"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        final PsiFile file = event.getData(CommonDataKeys.PSI_FILE);
        final boolean indexing = project != null && DumbService.isDumb(project);
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action.StauMetro.ShowWhatAddsUp.text"));
        presentation.setEnabled(project != null && !indexing && file != null && EditorElements.measures(file)
                && event.getData(CommonDataKeys.EDITOR) != null);
        presentation.setDescription(MetroBundle.message(
                indexing ? "ui.rerun.indexing" : "action.StauMetro.ShowWhatAddsUp.description"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        final Editor editor = event.getData(CommonDataKeys.EDITOR);
        final PsiFile file = event.getData(CommonDataKeys.PSI_FILE);
        if (project == null || editor == null || file == null) {
            return;
        }
        final int caret = editor.getCaretModel().getOffset();
        final DataContext context = event.getDataContext();
        ReadAction.nonBlocking(() -> breakdownsAt(file, caret))
                .inSmartMode(project)
                .withDocumentsCommitted(project)
                .expireWhen(editor::isDisposed)
                .coalesceBy(ShowBreakdownAction.class, editor)
                .finishOnUiThread(ModalityState.defaultModalityState(), found -> choose(project, editor, found, context))
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    /// The breakdowns of the values of the innermost method or class around the offset that has some.
    static @NotNull List<MetricBreakdown> breakdownsAt(@NotNull PsiFile file, int offset) {
        final List<MetricBreakdown> found = new ArrayList<>();
        if (!file.isValid()) {
            return found;
        }
        final LanguageSupport support = LanguageSupport.forFile(file);
        PsiElement element = file.findElementAt(offset);
        while (element != null && !(element instanceof PsiFileSystemItem) && found.isEmpty()) {
            // a class can have values of a method too: those of its initialization, which are not what the caret is at
            final boolean aClass = EditorElements.isClass(element, support);
            for (final Metric metric : MetricBreakdown.METRICS) {
                final MetricBreakdown breakdown = aClass == (metric.getLevel() == MetricLevel.METHOD)
                        ? null : MetricBreakdown.of(metric, element);
                if (breakdown != null) {
                    found.add(breakdown);
                }
            }
            element = element.getParent();
        }
        return found;
    }

    private static void choose(Project project, Editor editor, List<MetricBreakdown> found, DataContext context) {
        if (found.isEmpty()) {
            HintManager.getInstance().showErrorHint(editor, MetroBundle.message("breakdown.nothing-at-caret"));
            return;
        }
        final DefaultActionGroup metrics = new DefaultActionGroup();
        for (final MetricBreakdown breakdown : found) {
            metrics.add(new Choice(project, editor, breakdown));
        }
        JBPopupFactory.getInstance().createActionGroupPopup(MetroBundle.message("breakdown.action"), metrics, context,
                JBPopupFactory.ActionSelectionAid.NUMBERING, false).showInBestPositionFor(editor);
    }

    // `Cyclomatic Complexity 12`
    private static final class Choice extends DumbAwareAction {

        private final Project project;
        private final Editor editor;
        private final MetricBreakdown breakdown;

        Choice(Project project, Editor editor, MetricBreakdown breakdown) {
            super();
            this.project = project;
            this.editor = editor;
            this.breakdown = breakdown;
            getTemplatePresentation().setText(MetroBundle.message("breakdown.title",
                    breakdown.metric().getDisplayName(),
                    MetricValueFormat.format(breakdown.metric(), (double) breakdown.value())), false);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.BGT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent event) {
            final @Nullable PsiFile file = breakdown.element().getContainingFile();
            if (file != null) {
                BreakdownPopup.show(project, BreakdownRequest.of(project, breakdown.metric(),
                        breakdown.element()::getElement, ProfileLimits.ofInspection(file)::instance),
                        JBPopupFactory.getInstance().guessBestPopupLocation(editor));
            }
        }
    }
}
