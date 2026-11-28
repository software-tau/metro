package stau.metro.core;

import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

public non-sealed interface RunAccumulator extends MetricComputation {

    void start(@NotNull RunContext context);

    void processFile(@NotNull PsiFile file);

    void finish(@NotNull ResultSink sink);
}
