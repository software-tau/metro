package stau.metro.metrics.project;

import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ClassInheritorsSearch;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.StagedCount;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.JavaWalkingVisitor;
import stau.metro.run.TraversedFiles;

/// The polymorphism factor (MOOD): the actual overrides over the possible ones. A method that overrides a method of
/// the analysed scope is an override (unless its class is an interface); one that does not could be overridden in
/// every non-interface subclass of its class, anonymous and local ones included. The methods of anonymous and
/// local classes take part too. Constructors and static, private and, if they override nothing, final
/// methods are left out. The classes of the graph of a file of a language support ([InheritorMap#isSupportClass])
/// take part as Java classes do: their methods, the methods they override and their subclasses.
class PolymorphismFactorProjectCalculator extends VisitingAccumulator {

    private final StagedCount overrides = staging.count();
    private final StagedCount possibleOverrides = staging.count();
    // the classes of the files of a language support already counted in this run
    private final StagedSet<PsiClass> countedSupportClasses = staging.set();

    public PolymorphismFactorProjectCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaWalkingVisitor() {
            @Override
            public void visitClass(@NotNull PsiClass aClass) {
                super.visitClass(aClass);
                if (!(aClass instanceof PsiTypeParameter)) {
                    count(aClass);
                }
            }
        };
    }

    /// Counts each class of the graph of the file once in the run: files with `@JvmMultifileClass` share their file
    /// class.
    @Override
    protected void processSupportFile(@NotNull PsiFile file, @NotNull LanguageSupport support) {
        for (final PsiClass aClass : support.graphClasses(file)) {
            if (countedSupportClasses.add(aClass)) {
                count(aClass);
            }
        }
    }

    private void count(PsiClass aClass) {
        int subclasses = -1;
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (method.isConstructor() || method.hasModifierProperty(PsiModifier.STATIC)
                    || method.hasModifierProperty(PsiModifier.PRIVATE)) {
                continue;
            }
            if (overridesInScope(method)) {
                if (!aClass.isInterface()) {
                    overrides.increment();
                }
            } else if (!method.hasModifierProperty(PsiModifier.FINAL)) {
                if (subclasses < 0) {
                    subclasses = countSubclasses(aClass);
                }
                possibleOverrides.add(subclasses);
            }
        }
    }

    private boolean overridesInScope(PsiMethod method) {
        for (final PsiMethod superMethod : method.findSuperMethods()) {
            final PsiClass owner = superMethod.getContainingClass();
            if (owner != null && !(owner instanceof PsiCompiledElement)
                    && (owner.getLanguage().isKindOf(JavaLanguage.INSTANCE) || InheritorMap.isSupportClass(owner))
                    && TraversedFiles.isTraversed(context.getScope(), owner)) {
                return true;
            }
        }
        return false;
    }

    // every non-interface class of the scope that inherits from the class, directly or not, anonymous ones included
    // (so the bodies of the constants of an enum too)
    private int countSubclasses(PsiClass aClass) {
        if (aClass instanceof PsiAnonymousClass) {
            return 0;
        }
        final int[] count = {0};
        ClassInheritorsSearch.search(aClass, GlobalSearchScope.projectScope(aClass.getProject()), true, true, true)
                .forEach(inheritor -> {
                    ProgressManager.checkCanceled();
                    if (!inheritor.isInterface() && !(inheritor instanceof PsiCompiledElement)
                            && (inheritor.getLanguage().isKindOf(JavaLanguage.INSTANCE)
                            || InheritorMap.isSupportClass(inheritor))
                            && TraversedFiles.isTraversed(context.getScope(), inheritor)) {
                        count[0]++;
                    }
                    return true;
                });
        return count[0];
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), overrides.get(), possibleOverrides.get());
    }
}
