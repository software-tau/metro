package stau.metro.editor;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.settings.RunSettingsListener;

/// Highlights the open files of a project again when the measurement settings it shares change: the Kotlin files that
/// the editor measures follow them. Only that project: the others do not use its settings. Registered in `plugin.xml`
/// as a listener of [RunSettingsListener#TOPIC] of each project.
public final class RunSettingsRefresh implements RunSettingsListener {

    private static final @NonNls String REASON = "Stau Metro measurement settings of the project changed";

    private final Project project;

    public RunSettingsRefresh(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public void runSettingsChanged() {
        if (!project.isDisposed()) {
            DaemonCodeAnalyzer.getInstance(project).restart(REASON);
        }
    }
}
