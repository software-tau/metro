package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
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

    private final Set<AnalysisScope> running =
            Collections.newSetFromMap(Collections.synchronizedMap(new IdentityHashMap<>()));

    public static @NotNull RunningScopes getInstance(@NotNull Project project) {
        return project.getService(RunningScopes.class);
    }

    /// Marks the scope as being calculated, unless it already is.
    ///
    /// @return whether it was free, and is now taken by the caller, who must [#release] it
    public boolean claim(@NotNull AnalysisScope scope) {
        return running.add(scope);
    }

    /// The run that claimed the scope has ended.
    public void release(@NotNull AnalysisScope scope) {
        running.remove(scope);
    }

    public boolean isRunning(@NotNull AnalysisScope scope) {
        return running.contains(scope);
    }
}
