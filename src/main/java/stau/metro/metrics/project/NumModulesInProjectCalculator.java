package stau.metro.metrics.project;

import com.intellij.openapi.module.Module;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.psi.ElementLocation;

import java.util.HashSet;
import java.util.Set;

/// The number of distinct modules that hold at least one file of the run, of any type; a file outside every module
/// adds none.
class NumModulesInProjectCalculator extends VisitingAccumulator {

    private final Set<Module> modules = new HashSet<>();

    public NumModulesInProjectCalculator(Metric metric) {
        super(metric);
    }

    // Everything is read here, so that no visitor walks the files
    @Override
    protected boolean acceptsFile(@NotNull PsiFile file) {
        final Module module = ElementLocation.moduleOf(file);
        if (module != null) {
            modules.add(module);
        }
        return false;
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), modules.size());
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {
        };
    }
}
