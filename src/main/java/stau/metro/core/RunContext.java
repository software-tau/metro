package stau.metro.core;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public interface RunContext {

    @NotNull
    Project getProject();

    @NotNull
    AnalysisScope getScope();

    /// The files of the scope that the run visits, in the order of the scope: listed the first time they are asked
    /// for and the same list afterwards, so the scope is traversed once per run. Not a computation to call inside a
    /// read action.
    @NotNull
    List<VirtualFile> getTraversedFiles();

    @NotNull
    <T> T get(@NotNull RunInput<T> input);
}
