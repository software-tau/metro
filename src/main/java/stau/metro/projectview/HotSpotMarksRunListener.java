package stau.metro.projectview;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.settings.StauMetroConfig;

/// Hands each run that finishes in the IDE to the marks of the Project view ([HotSpotMarks]), when the option is on.
/// Registered in `plugin.xml` as a listener of [MetricsRunListener#TOPIC] of each project, so that the service is
/// created only once there is something to mark.
public final class HotSpotMarksRunListener implements MetricsRunListener {

    private final Project project;

    public HotSpotMarksRunListener(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public void runFinished(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        if (StauMetroConfig.getInstance().isMarkHotSpotsInProjectView() && !project.isDisposed()) {
            HotSpotMarks.getInstance(project).runFinished(run, profile);
        }
    }
}
