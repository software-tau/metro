package stau.metro.mcp;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;

/// Hands each run that finishes in the IDE to the tools of an assistant ([LastRun]). Registered in `stau.metro.mcp.xml`
/// as a listener of [MetricsRunListener#TOPIC] of each project.
public final class LastRunListener implements MetricsRunListener {

    private final Project project;

    public LastRunListener(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public void runFinished(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        LastRun.getInstance(project).finished(run, profile);
    }
}
