package stau.metro.run;

import com.intellij.openapi.project.Project;
import com.intellij.util.messages.Topic;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.MetricsProfile;

/// Told, on the message bus of a project, that a metrics run finished in the IDE: one of **Calculate Metrics**,
/// **Repeat Last Calculation** or a recalculation from the results tool window, the runs that the history keeps. In
/// the EDT, at the end of the callback of the run: once it is final, shown (in a tab still open) and on its way to the
/// history. A run without results is not told; nor is any run of the headless command.
public interface MetricsRunListener {

    @Topic.ProjectLevel
    Topic<MetricsRunListener> TOPIC = new Topic<>(MetricsRunListener.class, Topic.BroadcastDirection.NONE);

    /// @param run     the run, final: nobody writes it any longer
    /// @param profile the profile it was calculated with
    void runFinished(@NotNull MetricsRun run, @NotNull MetricsProfile profile);

    /// Tells the listeners of the project that the run finished.
    static void publish(@NotNull Project project, @NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        if (!project.isDisposed()) {
            project.getMessageBus().syncPublisher(TOPIC).runFinished(run, profile);
        }
    }
}
