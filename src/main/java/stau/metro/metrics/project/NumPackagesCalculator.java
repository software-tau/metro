package stau.metro.metrics.project;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.psi.ElementLocation;

import java.util.HashSet;
import java.util.Set;

/// The number of distinct packages that hold at least one class, by the package the Java files declare.
class NumPackagesCalculator extends VisitingAccumulator {

    private final Set<String> packages = new HashSet<>();

    public NumPackagesCalculator(Metric metric) {
        super(metric);
    }

    // Everything is read here, so that no visitor walks the files
    @Override
    protected boolean acceptsFile(@NotNull PsiFile file) {
        if (file instanceof PsiJavaFile javaFile && javaFile.getClasses().length > 0) {
            packages.add(ElementLocation.packageNameOf(javaFile));
        }
        return false;
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), packages.size());
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {
        };
    }
}
