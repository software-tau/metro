package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.util.messages.Topic;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/// The scopes that a run of [MetricsRunner#execute] is calculating in a project. An [AnalysisScope] is not
/// thread-safe: a run invalidates it and lists its files, so two runs over the same instance at once (Repeat Last
/// Calculation pressed twice, or a Recalculate of the results it opened) could list the files while the other one
/// clears them. Runs over different instances, two scopes chosen in the dialog, may run at once.
///
/// Scopes are told apart by identity, not by `equals`: what is shared is the object.
@Service(Service.Level.PROJECT)
public final class RunningScopes {

    /// Told, on the message bus of the project, when a run starts or ends, in the thread that starts or ends it.
    @Topic.ProjectLevel
    public static final Topic<Listener> TOPIC = new Topic<>(Listener.class, Topic.BroadcastDirection.NONE);

    /// Whoever shows whether something is being calculated.
    public interface Listener {

        void runningChanged();
    }

    private final Project project;
    private final Set<AnalysisScope> running =
            Collections.newSetFromMap(Collections.synchronizedMap(new IdentityHashMap<>()));

    public RunningScopes(@NotNull Project project) {
        this.project = project;
    }

    public static @NotNull RunningScopes getInstance(@NotNull Project project) {
        return project.getService(RunningScopes.class);
    }

    /// Marks the scope as being calculated, unless it already is.
    ///
    /// @return whether it was free, and is now taken by the caller, who must [#release] it
    public boolean claim(@NotNull AnalysisScope scope) {
        final boolean free = running.add(scope);
        if (free) {
            tell();
        }
        return free;
    }

    /// The run that claimed the scope has ended.
    public void release(@NotNull AnalysisScope scope) {
        if (running.remove(scope)) {
            tell();
        }
    }

    private void tell() {
        if (!project.isDisposed()) {
            project.getMessageBus().syncPublisher(TOPIC).runningChanged();
        }
    }

    public boolean isRunning(@NotNull AnalysisScope scope) {
        return running.contains(scope);
    }

    /// Whether some run is going on in the project.
    public boolean isAnyRunning() {
        return !running.isEmpty();
    }

    /// Whether a run of the whole project is going on, over any scope object.
    public boolean isRunningWholeProject() {
        synchronized (running) {
            return running.stream().anyMatch(scope -> scope.getScopeType() == AnalysisScope.PROJECT);
        }
    }
}
