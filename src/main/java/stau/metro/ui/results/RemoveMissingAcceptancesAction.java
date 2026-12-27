package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.HyperlinkAdapter;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.run.MetricsRun;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.SharedFiles;
import stau.metro.ui.LiteralText;

import javax.swing.event.HyperlinkEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/// Remove Acceptances of Missing Elements: removes the acceptances of the elements that the run of the view, one of the
/// whole project, no longer finds ([ProjectBaseline#removeMissing], over [Acceptances#missingIn]), after asking with
/// how many and which. Enabled only when the project has acceptances and for a run that can tell
/// ([Acceptances#undecidable]): not one of changed files, a module, a directory or another part of the project, nor a
/// snapshot, nor one that had unloaded modules, files of a language it could not measure or shared settings it did not
/// read exactly; the description of the disabled action says why. When the project does not share its measurement
/// options, the question says that those of this IDE decided what was measured. The balloon that says how many were
/// removed has an Undo link that gives them back.
///
/// It reads the run and the acceptances only, not the code, so it works while the IDE indexes.
class RemoveMissingAcceptancesAction extends DumbAwareAction implements TooltipDescriptionProvider {

    /// The acceptances the question lists at most; the rest are counted.
    static final int MAX_LISTED = 10;

    private final MetricsView view;
    private final Project project;

    RemoveMissingAcceptancesAction(@NotNull MetricsView view, @NotNull Project project) {
        super(MetroBundle.messagePointer("baseline.prune.action"), MetroBundle.messagePointer("baseline.prune.hint"),
                AllIcons.Actions.GC);
        this.view = view;
        this.project = project;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        final MetricsRun run = view.getCurrentRun();
        final Acceptances.Undecidable undecidable = run == null ? null : Acceptances.undecidable(run);
        final boolean noAcceptances = ProjectBaseline.acceptancesOf(project).isEmpty();
        event.getPresentation().setEnabled(ProjectBaseline.isWritable(project) && run != null
                && !view.isCalculating() && undecidable == null && !noAcceptances);
        final boolean readOnly = ProjectBaseline.isAvailable(project) && !ProjectBaseline.isWritable(project);
        final String description = readOnly ? ProjectBaseline.readOnlyText(project)
                : noAcceptances ? MetroBundle.message("baseline.prune.no-acceptances")
                : undecidable != null ? MetroBundle.message("baseline.prune.disabled", undecidable.text())
                : MetroBundle.message(view.isCalculating() ? "scope.already.running" : "baseline.prune.hint");
        event.getPresentation().setDescription(description);
        // in the popup of BaselineGroup, whose items show this property, not the description
        event.getPresentation().putClientProperty(ActionUtil.TOOLTIP_TEXT, description);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun run = view.getCurrentRun();
        if (run == null || view.isCalculating() || !ProjectBaseline.isWritable(project)) {
            return;
        }
        final ProjectBaseline baseline = ProjectBaseline.getInstance(project);
        final List<Acceptance> missing = baseline.missingIn(run);
        final ToolWindowManager toolWindows = ToolWindowManager.getInstance(project);
        if (missing.isEmpty()) {
            toolWindows.notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO,
                    MetroBundle.message("baseline.prune.none"));
            return;
        }
        final int answer = Messages.showOkCancelDialog(project, question(run, missing),
                MetroBundle.message("baseline.prune.action"), MetroBundle.message("baseline.prune.ok"),
                Messages.getCancelButton(), Messages.getQuestionIcon());
        if (answer != Messages.OK) {
            return;
        }
        // the views of the project follow the change (BaselineListener)
        final List<Acceptance> removed = baseline.removeMissing(run);
        if (removed.isEmpty()) {
            return;
        }
        toolWindows.notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO,
                MetroBundle.message("baseline.pruned", NumberTexts.formatCount(removed.size()),
                        StringUtil.escapeXmlEntities(SharedFiles.pathOf(project, ProjectBaseline.FILE_NAME))), null,
                new HyperlinkAdapter() {
                    @Override
                    protected void hyperlinkActivated(@NotNull HyperlinkEvent e) {
                        restore(removed);
                    }
                });
    }

    // How many, the first of them by metric and element, and why an element that exists may be among them: the settings
    // that decided what was measured, and the code that the project excludes from the metrics.
    // The dialog reads HTML, and the elements are those written in the baseline file, which may come from anyone
    private @NotNull @Nls String question(@NotNull MetricsRun run, @NotNull List<Acceptance> missing) {
        final List<String> lines = new ArrayList<>();
        lines.add(MetroBundle.message("baseline.prune.confirm", NumberTexts.formatCount(missing.size()),
                missing.size(), SharedFiles.pathOf(project, ProjectBaseline.FILE_NAME)));
        lines.add("");
        for (Acceptance acceptance : missing.subList(0, Math.min(missing.size(), MAX_LISTED))) {
            lines.add(acceptance.metricId() + " " + acceptance.element());
        }
        if (missing.size() > MAX_LISTED) {
            lines.add(MetroBundle.message("baseline.prune.more",
                    NumberTexts.formatCount(missing.size() - MAX_LISTED)));
        }
        lines.add("");
        lines.add(MetroBundle.message(run.getSettingsSource() == MetricsRun.SettingsSource.SHARED
                ? "baseline.prune.settings.shared" : "baseline.prune.settings.not-shared",
                SharedFiles.pathOf(project, ProjectRunSettings.FILE_NAME)));
        if (run.getExcludedFiles() > 0) {
            lines.add(MetroBundle.message("baseline.prune.excluded",
                    NumberTexts.formatCount(run.getExcludedFiles())));
        }
        return LiteralText.html(lines);
    }

    /// Undo: gives back the acceptances removed, but for those accepted again since then.
    void restore(@NotNull Collection<Acceptance> removed) {
        if (ProjectBaseline.isAvailable(project)) {
            ProjectBaseline.getInstance(project).restore(removed);
        }
    }
}
