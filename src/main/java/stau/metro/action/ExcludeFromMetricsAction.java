package stau.metro.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectCode;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.ui.results.ExcludedCodeChange;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/// Exclude from Metrics, in the menu of the Project view for the directories, packages and files with Java or Kotlin
/// code: adds those selected to the list of code that the project excludes ([ExcludedCode]). Only when everything
/// selected has code, and something of it is not excluded already; [IncludeInMetricsAction] is its opposite.
public final class ExcludeFromMetricsAction extends DumbAwareAction {

    public ExcludeFromMetricsAction() {
        super(MetroBundle.messagePointer("action.StauMetro.ExcludeFromMetrics.text"),
                MetroBundle.messagePointer("action.StauMetro.ExcludeFromMetrics.description"));
    }

    // It looks for code in the directories
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setText(MetroBundle.message("action.StauMetro.ExcludeFromMetrics.text"));
        event.getPresentation().setDescription(MetroBundle.message("action.StauMetro.ExcludeFromMetrics.description"));
        final Project project = event.getProject();
        final List<VirtualFile> selected = selected(event);
        event.getPresentation().setEnabledAndVisible(project != null && !notExcluded(project, selected).isEmpty()
                && selected.stream().allMatch(file -> ExcludedCode.entryFor(project, file) != null
                && ProjectCode.isIn(project, file)));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        if (project != null) {
            ExcludedCodeChange.exclude(project, notExcluded(project, selected(event)));
        }
    }

    /// The files and directories selected; none in a project that has no list.
    static @NotNull List<VirtualFile> selected(@NotNull AnActionEvent event) {
        final VirtualFile[] files = event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        return files == null || !ProjectRunSettings.isAvailable(event.getProject()) ? List.of() : Arrays.asList(files);
    }

    private static List<String> notExcluded(Project project, List<VirtualFile> files) {
        final ExcludedCode excluded = ExcludedCode.of(project);
        return files.stream().map(file -> ExcludedCode.entryFor(project, file)).filter(Objects::nonNull)
                .filter(path -> !excluded.covers(path)).toList();
    }
}
