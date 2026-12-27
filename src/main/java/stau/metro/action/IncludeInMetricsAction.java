package stau.metro.action;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectRunSettingsConfigurable;
import stau.metro.ui.results.ExcludedCodeChange;

import java.util.List;
import java.util.Objects;

/// Include in Metrics Again, in the menu of the Project view: takes the directories, packages and files selected away
/// from the list of code that the project excludes from the metrics ([ExcludedCode]). Only for those of the list. When
/// an entry that covers more than what is selected excludes it, such as that of a directory above or `**/generated`,
/// taking the entry away would measure more than asked for: the item then names it and opens the list.
public final class IncludeInMetricsAction extends DumbAwareAction {

    public IncludeInMetricsAction() {
        super(MetroBundle.messagePointer("action.StauMetro.IncludeInMetrics.text"),
                MetroBundle.messagePointer("action.StauMetro.IncludeInMetrics.description"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        final List<String> excluded = excluded(event);
        event.getPresentation().setEnabledAndVisible(!excluded.isEmpty());
        final List<String> wider = wider(event.getProject(), excluded);
        event.getPresentation().setText(wider.isEmpty() ? MetroBundle.message("action.StauMetro.IncludeInMetrics.text")
                : MetroBundle.message("excluded.by", String.join(", ", wider)), false);
        event.getPresentation().setDescription(MetroBundle.message(wider.isEmpty()
                ? "action.StauMetro.IncludeInMetrics.description" : "excluded.by.hint"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        final List<String> excluded = excluded(event);
        if (project == null || excluded.isEmpty()) {
            return;
        }
        if (wider(project, excluded).isEmpty()) {
            ExcludedCodeChange.include(project, excluded);
        } else {
            ProjectRunSettingsConfigurable.show(project);
        }
    }

    // The entries of what is selected and the list covers
    private static List<String> excluded(AnActionEvent event) {
        final Project project = event.getProject();
        final ExcludedCode list = ExcludedCode.of(project);
        return project == null ? List.of() : ExcludeFromMetricsAction.selected(event).stream()
                .map(file -> ExcludedCode.entryFor(project, file)).filter(Objects::nonNull).filter(list::covers)
                .toList();
    }

    // The entries of the list that would still exclude some of them without those of their own
    private static List<String> wider(Project project, List<String> excluded) {
        final ExcludedCode without = ExcludedCode.of(project).without(excluded);
        return excluded.stream().flatMap(path -> without.covering(path).stream()).distinct().toList();
    }
}
