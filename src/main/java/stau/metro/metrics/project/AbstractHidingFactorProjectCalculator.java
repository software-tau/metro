package stau.metro.metrics.project;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.CountsByKey;
import stau.metro.metrics.StagedCount;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.ElementLocation;

import java.util.List;
import java.util.Set;

/// The hiding factor of the project (MOOD), for one kind of member: the share of the members of the named classes
/// that other classes cannot see. A subclass says which members it counts: its visitor, a [ClassVisitor], calls
/// [#countMember] for each one, and [#supportMembers] gives those of a class of the graph of a file of a language
/// support.
abstract class AbstractHidingFactorProjectCalculator extends VisitingAccumulator {

    private final CountsByKey<String> classesPerPackage = staging.counts();
    private final CountsByKey<String> packageVisibleMembersPerPackage = staging.counts();
    private final StagedCount numMembers = staging.count();
    private final StagedCount numPublicMembers = staging.count();
    private final StagedCount numClasses = staging.count();
    // the visibility counted member by member; finish adds that of the public and package-visible members
    private final StagedCount memberVisibility = staging.count();
    // the classes of the files of a language support already counted in this run
    private final StagedSet<PsiClass> countedSupportClasses = staging.set();

    AbstractHidingFactorProjectCalculator(Metric metric) {
        super(metric);
    }

    // a protected member is visible to the subclasses and to the classes of its own package: the latter are counted
    // with the package-visible members, so only the subclasses of other packages are counted here
    private int getSubclassCountOutsidePackage(final PsiClass aClass) {
        int numSubclasses = 0;
        final String packageName = ElementLocation.packageNameOf(aClass);
        for (final PsiClass inheritor : context.get(InheritorMap.INPUT).getInheritors(aClass)) {
            if (!inheritor.isInterface() && !packageName.equals(ElementLocation.packageNameOf(inheritor))) {
                numSubclasses++;
            }
        }
        return numSubclasses;
    }

    // Leaves the state as it is: the end of a run may run again
    @Override
    public final void finish(@NotNull ResultSink sink) {
        long totalVisibility = memberVisibility.get() + numPublicMembers.get() * (numClasses.get() - 1);
        final Set<String> packages = classesPerPackage.keys();
        for (String aPackage : packages) {
            final int visibleMembers = packageVisibleMembersPerPackage.get(aPackage);
            final int classes = classesPerPackage.get(aPackage);
            totalVisibility += (long) visibleMembers * (classes - 1);
        }
        final long denominator = numMembers.get() * (numClasses.get() - 1);
        final long numerator = denominator - totalVisibility;
        sink.record(metric, context.getProject(), numerator, denominator);
    }

    /// Counts a member of a class of the population; members of anonymous and local classes belong to no class of
    /// it and are ignored.
    protected final void countMember(PsiMember member) {
        countMember(member, member.getContainingClass());
    }

    /// Like [#countMember(PsiMember)], but the class, its visibility, its package and its subclasses are those of
    /// `containingClass`: for a member that the compiler moves to another class (the `const val` of a
    /// `companion object` lives in the outer class), the class of the graph that owns it.
    private void countMember(PsiMember member, PsiClass containingClass) {
        if (containingClass == null || ClassTraits.isAnonymousOrLocal(containingClass)) {
            return;
        }
        numMembers.increment();

        if (member.hasModifierProperty(PsiModifier.PRIVATE)
                || containingClass.hasModifierProperty(PsiModifier.PRIVATE)) {
            return;
        }
        if (member.hasModifierProperty(PsiModifier.PROTECTED)
                || containingClass.hasModifierProperty(PsiModifier.PROTECTED)) {
            memberVisibility.add(getSubclassCountOutsidePackage(containingClass));
            packageVisibleMembersPerPackage.increment(ElementLocation.packageNameOf(containingClass));
        } else if ((member.hasModifierProperty(PsiModifier.PUBLIC) || containingClass.isInterface())
                && containingClass.hasModifierProperty(PsiModifier.PUBLIC)) {
            numPublicMembers.increment();
        } else {
            packageVisibleMembersPerPackage.increment(ElementLocation.packageNameOf(containingClass));
        }
    }

    /// Counts each class of the graph of the file once in the run (files with `@JvmMultifileClass` share their file
    /// class) as a class of the population, and its members of the kind of the factor.
    @Override
    protected final void processSupportFile(@NotNull PsiFile file, @NotNull LanguageSupport support) {
        for (final PsiClass aClass : support.graphClasses(file)) {
            if (ClassTraits.isAnonymousOrLocal(aClass) || !countedSupportClasses.add(aClass)) {
                continue;
            }
            countClass(aClass);
            for (final PsiMember member : supportMembers(aClass, support)) {
                countMember(member, aClass);
            }
        }
    }

    /// The members of the kind of the factor of a class of the graph of a file that the support handles.
    protected abstract @NotNull List<? extends PsiMember> supportMembers(@NotNull PsiClass aClass,
                                                                       @NotNull LanguageSupport support);

    private void countClass(PsiClass aClass) {
        numClasses.increment();
        classesPerPackage.increment(ElementLocation.packageNameOf(aClass));
    }

    /// Visits the classes of the population and counts them; a subclass adds the member visit.
    protected class ClassVisitor extends JavaRecursiveElementWalkingVisitor {

        @Override
        public void visitClass(@NotNull PsiClass aClass) {
            super.visitClass(aClass);
            if (ClassTraits.isAnonymousOrLocal(aClass)) {
                return;
            }
            countClass(aClass);
        }
    }
}
