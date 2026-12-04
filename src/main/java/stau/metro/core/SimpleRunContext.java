package stau.metro.core;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.run.TraversedFiles;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/// The [RunContext] of one run: it keeps the value of each [RunInput] the first time it is asked for. A failed
/// computation keeps nothing; an input that asks for itself, directly or through others, fails with an
/// [IllegalStateException]. The computation of an input runs with the lock of the context held, so that two threads
/// never compute the same input twice. It also lists the files of the scope that the run visits
/// ([TraversedFiles#list]) the first time they are asked for, and keeps the list.
public final class SimpleRunContext implements RunContext {

    private final Project project;
    private final AnalysisScope scope;
    private final Map<RunInput<?>, Object> values = new HashMap<>();
    private final Set<RunInput<?>> computing = Collections.newSetFromMap(new IdentityHashMap<>());
    private List<VirtualFile> traversedFiles = null;

    public SimpleRunContext(@NotNull Project project, @NotNull AnalysisScope scope) {
        this.project = project;
        this.scope = scope;
    }

    @Override
    @NotNull
    public Project getProject() {
        return project;
    }

    @Override
    @NotNull
    public AnalysisScope getScope() {
        return scope;
    }

    @Override
    @NotNull
    public synchronized List<VirtualFile> getTraversedFiles() {
        if (traversedFiles == null) {
            traversedFiles = TraversedFiles.list(scope);
        }
        return traversedFiles;
    }

    @Override
    @NotNull
    @SuppressWarnings("unchecked")
    public synchronized <T> T get(@NotNull RunInput<T> input) {
        final Object known = values.get(input);
        if (known != null) {
            return (T) known;
        }
        if (!computing.add(input)) {
            throw new IllegalStateException("Circular dependency between run inputs: " + input
                    + " asks for itself");
        }
        try {
            final T value = Objects.requireNonNull(input.compute(this), () -> input + " computed null");
            values.put(input, value);
            return value;
        } finally {
            computing.remove(input);
        }
    }
}
