package stau.metro.metrics.project;

import com.intellij.openapi.util.Pair;
import com.intellij.psi.*;
import com.intellij.psi.util.MethodSignature;
import com.intellij.psi.util.MethodSignatureUtil;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.StagedCount;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JavaWalkingVisitor;
import stau.metro.metrics.psi.SuperMethods;

/// The method inheritance factor (MOOD): the methods that the named classes inherit, over the methods they declare
/// plus those they inherit, by the rules of JLS 8.4.8. Only methods of ancestors whose source is in the project are
/// inherited. The classes of the graph of a file of a language support count too, with the methods that Java does not
/// see ([LanguageSupport#hiddenMethods]); the methods that their language generated are not inherited.
class MethodInheritanceFactorProjectCalculator extends VisitingAccumulator {

    private final StagedCount inherited = staging.count();
    private final StagedCount available = staging.count();
    // the classes of the files of a language support already counted in this run
    private final StagedSet<PsiClass> countedSupportClasses = staging.set();

    public MethodInheritanceFactorProjectCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaWalkingVisitor() {
            @Override
            public void visitClass(@NotNull PsiClass aClass) {
                super.visitClass(aClass);
                if (!ClassTraits.isAnonymousOrLocal(aClass)) {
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
                final int hidden = support.countHiddenInherited(aClass);
                inherited.add(hidden);
                available.add(hidden);
            }
        }
    }

    private void count(PsiClass aClass) {
        available.add(ClassMembers.writtenMethods(aClass).size());
        for (final PsiMethod method : mostDerivedInherited(aClass)) {
            if (!ClassTraits.isCompiled(method.getContainingClass())) {
                inherited.increment();
                available.increment();
            }
        }
        countInheritedStatics(aClass);
    }

    // The inherited instance methods visible on the class, keeping for each signature the most-derived versions: a
    // method is dropped when the class declares its signature or a subtype of its owner declares it too, and one of an
    // interface also when the class inherits a concrete one from its superclass (isImplementedByASuperclass). Two
    // versions whose owners are unrelated (two interfaces, or an abstract superclass that does not implement the method
    // and an interface) are both kept. A method of the class that nobody wrote hides too (ClassMembers.ownSignatures).
    // An inherited one that its language generated is left out after the most-derived are chosen
    private static List<PsiMethod> mostDerivedInherited(PsiClass aClass) {
        final Set<MethodSignature> ownSignatures = ClassMembers.ownSignatures(aClass);
        final Set<PsiMethod> overridden = SuperMethods.unseenOverridden(aClass);
        final Map<MethodSignature, Set<PsiMethod>> bySignature = MethodSignatureUtil.createErasedMethodSignatureMap();
        for (final Pair<PsiMethod, PsiSubstitutor> pair : aClass.getAllMethodsAndTheirSubstitutors()) {
            final PsiMethod method = pair.getFirst();
            final PsiClass owner = method.getContainingClass();
            if (owner == null || owner.equals(aClass) || method.isConstructor() || overridden.contains(method)
                    || !ClassMembers.isInherited(method, aClass)
                    || method.hasModifierProperty(PsiModifier.STATIC)) {
                continue;
            }
            final MethodSignature signature = method.getSignature(pair.getSecond());
            if (!ownSignatures.contains(signature)) {
                bySignature.computeIfAbsent(signature, key -> new LinkedHashSet<>()).add(method);
            }
        }
        final List<PsiMethod> result = new ArrayList<>();
        for (final Set<PsiMethod> versions : bySignature.values()) {
            final boolean implemented = versions.size() > 1 && !aClass.isInterface()
                    && isImplementedByASuperclass(versions);
            for (final PsiMethod method : versions) {
                if (implemented && method.getContainingClass().isInterface()) {
                    continue;
                }
                if (versions.stream().noneMatch(other -> other != method
                        && other.getContainingClass().isInheritor(method.getContainingClass(), true))
                        && !ClassMembers.isGenerated(method)) {
                    result.add(method);
                }
            }
        }
        return result;
    }

    // Whether, of the versions of a method that a class inherits, that of the nearest superclass with one is concrete:
    // the class inherits it and none of those of its interfaces, abstract or default (JLS 8.4.8). An interface has no
    // superclass: the methods of java.lang.Object say nothing of it
    private static boolean isImplementedByASuperclass(Set<PsiMethod> versions) {
        PsiMethod nearest = null;
        for (final PsiMethod method : versions) {
            final PsiClass owner = method.getContainingClass();
            if (!owner.isInterface()
                    && (nearest == null || owner.isInheritor(nearest.getContainingClass(), true))) {
                nearest = method;
            }
        }
        return nearest != null && !nearest.hasModifierProperty(PsiModifier.ABSTRACT);
    }

    // The static methods of the superclasses are inherited too (mostDerivedInherited leaves them out): those of the
    // ancestor classes whose source is in the project, if their access lets the class inherit them and neither the class
    // nor a nearer ancestor hides them, with a method of the same signature and any access (JLS 8.4.8.2)
    private void countInheritedStatics(PsiClass aClass) {
        final Set<PsiClass> visited = new LinkedHashSet<>();
        visited.add(aClass);
        for (PsiClass ancestor = aClass.getSuperClass(); ancestor != null && !ClassTraits.isCompiled(ancestor)
                && visited.add(ancestor); ancestor = ancestor.getSuperClass()) {
            for (final PsiMethod method : ClassMembers.declaredMethods(ancestor)) {
                if (method.hasModifierProperty(PsiModifier.STATIC)
                        && ClassMembers.isInherited(method, aClass) && !isHidden(method, ancestor, visited)) {
                    inherited.increment();
                    available.increment();
                }
            }
        }
    }

    // Whether one of the classes from the heir up to the owner of the static method, which is the last one, hides it
    private static boolean isHidden(PsiMethod method, PsiClass owner, Set<PsiClass> heirAndAncestors) {
        final MethodSignature signature = method.getSignature(PsiSubstitutor.EMPTY);
        for (final PsiClass nearer : heirAndAncestors) {
            if (nearer.equals(owner)) {
                return false;
            }
            for (final PsiMethod other : nearer.findMethodsByName(method.getName(), false)) {
                if (!other.isConstructor() && MethodSignatureUtil.areSignaturesErasureEqual(
                        other.getSignature(PsiSubstitutor.EMPTY), signature)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), inherited.get(), available.get());
    }
}
