package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Ref;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.ci.CiProject;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.i18n.MetroBundle;
import stau.metro.projectview.HotSpotMarks;
import stau.metro.settings.SharedFiles;
import stau.metro.ui.ci.CiSetup;
import stau.metro.ui.ci.SetUpCiDialog;
import stau.metro.ui.results.BaselineFromRun;
import stau.metro.ui.results.MetricsView;

/// Set Up Continuous Integration...: writes the job of GitHub Actions or GitLab that runs the command of the plugin over
/// the project, from a dialog that shows the file ([SetUpCiDialog]). In the menu of the tool window, in the Baseline
/// button of the results and in the notification of the first baseline of a project; elsewhere it is found by its name.
public final class SetUpCiAction extends DumbAwareAction implements TooltipDescriptionProvider {

    public SetUpCiAction() {
        super(MetroBundle.messagePointer("action.StauMetro.SetUpCi.text"),
                MetroBundle.messagePointer("action.StauMetro.SetUpCi.description"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action.StauMetro.SetUpCi.text"));
        final String description = MetroBundle.message("action.StauMetro.SetUpCi.description");
        presentation.setDescription(description);
        // The items of the Baseline popup show this property, not the description
        presentation.putClientProperty(ActionUtil.TOOLTIP_TEXT, description);
        presentation.setEnabled(project != null && SharedFiles.directoryOf(project) != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        if (project == null) {
            return;
        }
        // The files are read from the disk, where Git looks at them too
        FileDocumentManager.getInstance().saveAllDocuments();
        final HotSpotMarks.RunToMark shown = MetricsView.shownRunIn(project);
        final Ref<CiProject> facts = new Ref<>();
        final Ref<SetUpCiDialog.Results> results = new Ref<>();
        final boolean read = ProgressManager.getInstance().runProcessWithProgressSynchronously(
                () -> {
                    facts.set(CiProject.read(project));
                    if (shown != null) {
                        results.set(resultsOf(shown, ProjectBaseline.acceptancesOf(project)));
                    }
                }, MetroBundle.message("ci.reading"), true, project);
        if (!read || facts.isNull()) {
            return;
        }
        final SetUpCiDialog dialog = new SetUpCiDialog(project, facts.get(), results.get());
        dialog.show();
        if (dialog.isOK()) {
            new CiSetup(project, facts.get(), dialog.choices()).apply(profile ->
                    // Every row, so that what is accepted can be looked at
                    MetricsLauncher.launch(project, new AnalysisScope(project), profile, false,
                            run -> BaselineFromRun.create(project, run, profile, false)));
        }
    }

    // What the results on the screen have, judged as the job does: with what the project accepts
    static @NotNull SetUpCiDialog.Results resultsOf(@NotNull HotSpotMarks.RunToMark shown,
                                                    @NotNull Acceptances accepted) {
        final HotSpotReport report = HotSpotFinder.find(shown.run(), null, shown.profile(), accepted, false);
        return new SetUpCiDialog.Results(shown.profile(), report.errorCount(), report.hotSpots().size());
    }
}
