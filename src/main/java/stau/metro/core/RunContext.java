package stau.metro.core;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

public interface RunContext {

    @NotNull
    Project getProject();

    @NotNull
    AnalysisScope getScope();

    @NotNull
    <T> T get(@NotNull RunInput<T> input);
}
