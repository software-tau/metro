package stau.metro.metrics.packages;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiPackage;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.CountsByKey;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.ElementLocation;
import stau.metro.metrics.psi.JavaWalkingVisitor;
import stau.metro.metrics.psi.TestSources;

/**
 * Collects, per package, the counts behind Robert Martin's package metrics: classes, abstract classes, the distinct
 * classes of other packages that depend on the package (afferent) and the classes of the package that depend on other
 * packages (efferent). Anonymous and local classes, and the classes declared inside them, are part of their enclosing
 * class, and test classes are left out of every count. Couplings are only collected by metrics that declare {@code DependencyMap.INPUT}.
 */
abstract class AbstractPackageCouplingCalculator extends VisitingAccumulator {

    private final CountsByKey<PsiPackage> numClassesPerPackage = staging.counts();
    private final CountsByKey<PsiPackage> numAbstractClassesPerPackage = staging.counts();
    // the classes of other packages that depend on each package, each counted once per package
    private final StagedSet<Afferent> afferentClasses = staging.set();
    private final CountsByKey<PsiPackage> afferentCouplingPerPackage = staging.counts();
    private final CountsByKey<PsiPackage> efferentCouplingPerPackage = staging.counts();
    // the classes of the files of a language support already counted in this run
    private final StagedSet<PsiClass> countedSupportClasses = staging.set();

    // A class of another package that depends on a class of the package
    private record Afferent(PsiPackage aPackage, PsiClass dependent) {
    }

    AbstractPackageCouplingCalculator(Metric metric) {
        super(metric);
    }

    protected abstract void postPackage(ResultSink sink, PsiPackage aPackage, int numClasses, int numAbstractClasses,
                                        int afferentCoupling, int efferentCoupling);

    @Override
    public void finish(@NotNull ResultSink sink) {
        for (PsiPackage aPackage : numClassesPerPackage.keys()) {
            postPackage(sink, aPackage, numClassesPerPackage.get(aPackage),
                    numAbstractClassesPerPackage.get(aPackage),
                    afferentCouplingPerPackage.get(aPackage),
                    efferentCouplingPerPackage.get(aPackage));
        }
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new Visitor();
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

    private class Visitor extends JavaWalkingVisitor {

        @Override
        public void visitClass(@NotNull PsiClass aClass) {
            super.visitClass(aClass);
            processClass(aClass);
        }
    }

    private void processClass(PsiClass aClass) {
        // anonymous and local classes and the classes inside them are part of their enclosing class, as in the
        // dependency map; test classes are left out
        if (ClassTraits.isUnnamed(aClass) || TestSources.isTest(aClass)) {
            return;
        }
        final PsiPackage currentPackage = ElementLocation.packageOf(aClass);
        if (currentPackage == null) {
            return;
        }
        numClassesPerPackage.increment(currentPackage);
        if (aClass.isInterface() || ClassTraits.isAbstract(aClass)) {
            numAbstractClassesPerPackage.increment(currentPackage);
        }
        if (!metric.getInputs().contains(DependencyMap.INPUT)) {
            return;
        }
        final DependencyMap dependencyMap = dependencyMap();
        for (PsiClass dependent : dependencyMap.calculateDependents(aClass)) {
            if (isOutsideProductionClass(dependent, currentPackage)
                    && afferentClasses.add(new Afferent(currentPackage, dependent))) {
                afferentCouplingPerPackage.increment(currentPackage);
            }
        }
        for (PsiClass dependency : dependencyMap.calculateDependencies(aClass)) {
            // as Ca, which only the files of the scope can feed: classes outside it do not count
            if (dependencyMap.isAnalysed(dependency) && isOutsideProductionClass(dependency, currentPackage)) {
                efferentCouplingPerPackage.increment(currentPackage);
                break; // the class counts once, however many outside classes it uses
            }
        }
    }

    private static boolean isOutsideProductionClass(PsiClass aClass, PsiPackage aPackage) {
        final PsiPackage classPackage = ElementLocation.packageOf(aClass);
        return classPackage != null && !classPackage.equals(aPackage) && !TestSources.isTest(aClass);
    }
}
