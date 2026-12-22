package stau.metro.metrics.project;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.StagedCount;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JavaWalkingVisitor;

/// The coupling factor (MOOD): the ordered pairs of named classes of the scope in which the first depends on the
/// second, over all the ordered pairs of distinct classes. Depending on an ancestor is not coupling.
class CouplingFactorProjectCalculator extends VisitingAccumulator {

    private final StagedCount numClasses = staging.count();
    private final StagedCount numCouplings = staging.count();
    // the classes of the files of a language support already counted in this run
    private final StagedSet<PsiClass> countedSupportClasses = staging.set();

    public CouplingFactorProjectCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaWalkingVisitor() {
            @Override
            public void visitClass(@NotNull PsiClass aClass) {
                super.visitClass(aClass);
                processClass(aClass);
            }
        };
    }

    /// Counts each class of the graph of the file once in the run: files with `@JvmMultifileClass` share their file
    /// class. A class that its language folds into another ([LanguageSupport#dependencyNodeOf]: a Kotlin companion
    /// object) is part of that one, as in the dependency map, and does not count on its own.
    @Override
    protected void processSupportFile(@NotNull PsiFile file, @NotNull LanguageSupport support) {
        for (final PsiClass aClass : support.graphClasses(file)) {
            if (support.dependencyNodeOf(aClass).equals(aClass) && countedSupportClasses.add(aClass)) {
                processClass(aClass);
            }
        }
    }

    private void processClass(PsiClass aClass) {
        // the classes of the dependency map: a class inside an anonymous or a local class is part of the class that
        // holds them
        if (ClassTraits.isUnnamed(aClass)) {
            return;
        }
        final DependencyMap map = dependencyMap();
        numClasses.increment();
        for (final PsiClass dependency : map.calculateDependencies(aClass)) {
            if (map.isAnalysed(dependency) && !aClass.isInheritor(dependency, true)) {
                numCouplings.increment();
            }
        }
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), numCouplings.get(), numClasses.get() * (numClasses.get() - 1));
    }
}
