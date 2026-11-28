package stau.metro.metrics.packages;

import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiPackage;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.psi.ElementLocation;

import java.util.HashSet;
import java.util.Set;
import java.util.function.ToIntBiFunction;

/**
 * A package metric read from the dependency map of the run: every package of the analysed files (Java files and the
 * files of a language support) gets {@code measure(map, package)}. The metric's definition supplies the query.
 */
final class PackageDependencyCalculator extends VisitingAccumulator {

    private final ToIntBiFunction<DependencyMap, PsiPackage> measure;
    private final Set<PsiPackage> packages = new HashSet<>();

    public PackageDependencyCalculator(Metric metric, ToIntBiFunction<DependencyMap, PsiPackage> measure) {
        super(metric);
        this.measure = measure;
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        final DependencyMap dependencyMap = dependencyMap();
        for (final PsiPackage aPackage : packages) {
            sink.record(metric, aPackage, measure.applyAsInt(dependencyMap, aPackage));
        }
    }

    /// The package of the file, as for a Java file.
    @Override
    protected void processSupportFile(@NotNull PsiFile file, @NotNull LanguageSupport support) {
        addPackageOf(file);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new Visitor();
    }

    private class Visitor extends JavaRecursiveElementVisitor {

        @Override
        public void visitJavaFile(@NotNull PsiJavaFile file) {
            addPackageOf(file);
        }
    }

    private void addPackageOf(PsiFile file) {
        final PsiPackage aPackage = ElementLocation.packageOf(file);
        if (aPackage != null) {
            packages.add(aPackage);
        }
    }
}
