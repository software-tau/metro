package stau.metro.metrics.project;

import com.intellij.lang.java.JavaLanguage;
import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The polymorphism factor (MOOD): the actual overrides over the possible ones. A method that overrides a method of
/// the analysed scope is an override (unless its class is an interface); one that does not could be overridden in
/// every non-interface subclass of its class, anonymous and local ones included. The methods of anonymous and
/// local classes take part too: the definition takes every class of the system. Constructors and static, private and,
/// if they override nothing, final methods are left out. The classes of the graph of a file of a language support
/// ([InheritorMap#isSupportClass]) and those that it has for the anonymous and local ones
/// ([LanguageSupport#unnamedClasses]) take part as Java classes do. The view that Java has of the latter may leave
/// supertypes out, so the support says what they extend ([LanguageSupport#superclassesOf]) and what their methods
/// override ([LanguageSupport#unseenSuperMethods]): each is counted from its side, as a subclass of its superclasses.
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
    /// class. The classes without a name are of one file only.
    @Override
    protected void processSupportFile(@NotNull PsiFile file, @NotNull LanguageSupport support) {
        for (final PsiClass aClass : support.graphClasses(file)) {
            if (countedSupportClasses.add(aClass)) {
                count(aClass);
            }
        }
        final List<PsiClass> unnamed = support.unnamedClasses(file);
        // many of them extend the same few classes
        final Map<PsiClass, Integer> newMethods = new HashMap<>();
        for (final PsiClass aClass : unnamed) {
            overrides.add(methodsOf(aClass, support).overriding());
            for (final PsiClass superclass : support.superclassesOf(aClass)) {
                if (isInScope(superclass)) {
                    possibleOverrides.add(newMethods.computeIfAbsent(superclass, owner -> methodsOf(owner,
                            unnamed.contains(owner) ? support : null).overridable()));
                }
            }
        }
    }

    private void count(PsiClass aClass) {
        final Methods methods = methodsOf(aClass, null);
        if (!aClass.isInterface()) {
            overrides.add(methods.overriding());
        }
        if (methods.overridable() > 0) {
            possibleOverrides.add(methods.overridable() * countSubclasses(aClass));
        }
    }

    // How many methods of a class override one of the scope, and how many override none and could be overridden
    private record Methods(int overriding, int overridable) {
    }

    // `unnamedOf` is the support of a class of its unnamedClasses, `null` for any other class
    private Methods methodsOf(PsiClass aClass, @Nullable LanguageSupport unnamedOf) {
        int overriding = 0;
        int overridable = 0;
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (method.isConstructor() || method.hasModifierProperty(PsiModifier.STATIC)
                    || method.hasModifierProperty(PsiModifier.PRIVATE)) {
                continue;
            }
            if (overridesInScope(method) || unnamedOf != null
                    && unnamedOf.unseenSuperMethods(method).stream().anyMatch(this::isDeclaredInScope)) {
                overriding++;
            } else if (!method.hasModifierProperty(PsiModifier.FINAL)) {
                overridable++;
            }
        }
        return new Methods(overriding, overridable);
    }

    private boolean overridesInScope(PsiMethod method) {
        for (final PsiMethod superMethod : method.findSuperMethods()) {
            if (isInScope(superMethod.getContainingClass())) {
                return true;
            }
        }
        return false;
    }

    private boolean isInScope(@Nullable PsiClass aClass) {
        return aClass != null && !(aClass instanceof PsiCompiledElement)
                && (aClass.getLanguage().isKindOf(JavaLanguage.INSTANCE) || InheritorMap.isSupportClass(aClass)
                        || isUnnamedSupportClass(aClass))
                && TraversedFiles.isTraversed(context.getScope(), aClass);
    }

    // Whether the class, not of Java, is one that a support has for an anonymous or local class
    private static boolean isUnnamedSupportClass(PsiClass aClass) {
        final PsiFile file = aClass.getNavigationElement().getContainingFile();
        final LanguageSupport support = file == null ? null : LanguageSupport.forFile(file);
        return support != null && support.unnamedClasses(file).contains(aClass);
    }

    // Whether the declaration, of any language, is of a file of the scope whose classes Java sees
    private boolean isDeclaredInScope(PsiElement declaration) {
        final PsiFile file = declaration.getContainingFile();
        final LanguageSupport support = file == null ? null : LanguageSupport.forFile(file);
        return (file instanceof PsiJavaFile || support != null && support.hasJavaView(file))
                && TraversedFiles.isTraversed(context.getScope(), declaration);
    }

    // every non-interface class of the scope that inherits from the class, directly or not, anonymous ones included
    // (so the bodies of the constants of an enum too), but those without a name of a support, counted from their side
    private int countSubclasses(PsiClass aClass) {
        if (aClass instanceof PsiAnonymousClass) {
            return 0;
        }
        int count = 0;
        for (final PsiClass inheritor : context.get(InheritorMap.INPUT).getInheritorsWithAnonymousAndLocal(aClass)) {
            if (!inheritor.isInterface()) {
                count++;
            }
        }
        return count;
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), overrides.get(), possibleOverrides.get());
    }
}
