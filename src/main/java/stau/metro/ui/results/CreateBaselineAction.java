package stau.metro.ui.results;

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
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.SharedFiles;
import stau.metro.ui.LiteralText;

import javax.swing.Icon;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import java.util.List;
import java.util.Map;

/// Create Baseline from This Run: accepts every value of the run of the view beyond a threshold of its profile, so
/// that the Summary shows only what is new or worse from then on ([Acceptances#withBaselineOf]). Those of a run of a
/// module or a directory are accepted under the keys of the whole project, looked for under a progress that can be
/// cancelled ([AcceptanceActions#withProjectKeys]).
///
/// It asks first only when some values got worse since they were accepted: they are what the baseline is there to show,
/// and accepting them again hides them. Any other time the balloon that says what changed is enough, as its Undo link
/// gives back the acceptances there were ([ProjectBaseline#undo]).
///
/// Not for a run of the files changed since a reference ([MetricsRun#isPartial]), as `--update-baseline` in the CI
/// command: its packages, modules, file types and project have the values of those files only, which would replace what
/// is accepted of them or remove it. Nor when the file of the acceptances is kept as it is
/// ([ProjectBaseline#isReadOnly]). The description of the disabled action says why.
class CreateBaselineAction extends DumbAwareAction implements TooltipDescriptionProvider {

    private final MetricsView view;
    private final Project project;

    CreateBaselineAction(@NotNull MetricsView view, @NotNull Project project) {
        // without an icon: a check mark, as the button of BaselineGroup has, says in a menu that the option is on
        super(MetroBundle.messagePointer("baseline.create.action"),
                MetroBundle.messagePointer("baseline.create.hint"), (Icon) null);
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
        final boolean partial = run != null && run.isPartial();
        event.getPresentation().setEnabled(ProjectBaseline.isWritable(project) && run != null && !partial
                && view.getCurrentProfile() != null && !view.isCalculating());
        final boolean readOnly = ProjectBaseline.isAvailable(project) && !ProjectBaseline.isWritable(project);
        final String description = readOnly ? ProjectBaseline.readOnlyText(project)
                : MetroBundle.message(partial ? "baseline.create.disabled"
                        : view.isCalculating() ? "scope.already.running" : "baseline.create.hint");
        event.getPresentation().setDescription(description);
        // in the popup of BaselineGroup, whose items show this property, not the description
        event.getPresentation().putClientProperty(ActionUtil.TOOLTIP_TEXT, description);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun run = view.getCurrentRun();
        final MetricsProfile profile = view.getCurrentProfile();
        if (run == null || run.isPartial() || profile == null || !ProjectBaseline.isWritable(project)) {
            return;
        }
        // a run of a module or a directory does not know the elements of the same name out of it
        AcceptanceActions.withProjectKeys(project, run,
                run.hasKeysOfProject() ? Map.of() : Acceptances.beyondThresholds(run, profile),
                projectKeys -> create(run, profile, projectKeys));
    }

    private void create(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                        @NotNull Map<MetricLevel, Map<String, String>> projectKeys) {
        final ProjectBaseline baseline = ProjectBaseline.getInstance(project);
        Acceptances before = baseline.getAcceptances();
        Acceptances.Baseline created = before.withBaselineOf(run, profile, projectKeys);
        if (created.worsened() > 0) {
            if (!confirms(created)) {
                return;
            }
            // the file may have changed on disk while the question was open
            before = baseline.getAcceptances();
            created = before.withBaselineOf(run, profile, projectKeys);
        }
        // the views of the project follow the change (BaselineListener)
        baseline.replace(created.acceptances());
        final Acceptances replaced = before;
        final Acceptances left = created.acceptances();
        final String file = SharedFiles.pathOf(project, ProjectBaseline.FILE_NAME);
        showNotice(noticeOf(file, before, created), new HyperlinkAdapter() {
            @Override
            protected void hyperlinkActivated(@NotNull HyperlinkEvent e) {
                if (ProjectBaseline.isAvailable(project)) {
                    ProjectBaseline.getInstance(project).undo(replaced, left);
                }
            }
        });
    }

    private boolean confirms(@NotNull Acceptances.Baseline created) {
        final String question = LiteralText.html(List.of(
                MetroBundle.message("baseline.update.confirm", NumberTexts.formatCount(created.accepted())),
                MetroBundle.message("baseline.update.confirm.worse", NumberTexts.formatCount(created.worsened()))));
        return Messages.showOkCancelDialog(project, question, MetroBundle.message("baseline.update.ok"),
                MetroBundle.message("baseline.update.ok"), Messages.getCancelButton(), Messages.getQuestionIcon())
                == Messages.OK;
    }

    /// Shows the balloon of the tool window; the headless tests take what it would show.
    ///
    /// @param undo what its Undo link does
    void showNotice(@NotNull @Nls String notice, @NotNull HyperlinkListener undo) {
        ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO, notice,
                null, undo);
    }

    /// What happened to the acceptances, as HTML, whose lines the balloon does not wrap: a baseline created, brought up
    /// to date or left without acceptances, with an Undo link, or that nothing changed, without it.
    ///
    /// @param path the file of the acceptances, as [SharedFiles#pathOf] names it
    static @NotNull @Nls String noticeOf(@NotNull String path, @NotNull Acceptances before,
                                         @NotNull Acceptances.Baseline created) {
        final String file = StringUtil.escapeXmlEntities(path);
        // The formatted number is shown; the plain one chooses the singular or the plural
        final int accepted = created.accepted();
        final String count = NumberTexts.formatCount(accepted);
        if (created.acceptances().equals(before)) {
            return accepted == 0 ? MetroBundle.message("baseline.create.nothing")
                    : MetroBundle.message("baseline.update.unchanged", count, file);
        }
        if (created.acceptances().isEmpty()) {
            return MetroBundle.message("baseline.update.emptied", file);
        }
        if (before.isEmpty()) {
            return MetroBundle.message("baseline.created", count, file, accepted);
        }
        return MetroBundle.message("baseline.updated", count, file, accepted,
                NumberTexts.formatCount(created.changed()), NumberTexts.formatCount(created.removed()));
    }
}
