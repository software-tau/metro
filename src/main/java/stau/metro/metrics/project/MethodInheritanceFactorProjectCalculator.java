package stau.metro.metrics.project;

import com.intellij.openapi.util.Pair;
import com.intellij.psi.*;
import com.intellij.psi.util.MethodSignature;
import com.intellij.psi.util.MethodSignatureUtil;

import java.util.ArrayList;
import java.util.HashSet;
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

/// The method inheritance factor (MOOD): the methods that the named classes inherit, over the methods they declare
/// plus those they inherit. Only methods of ancestors whose source is in the project are inherited. The classes of
/// the graph of a file of a language support count too; the methods that their language generated are not inherited.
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
            }
        }
    }

    private void count(PsiClass aClass) {
        available.add(ClassMembers.declaredMethods(aClass).length);
        for (final PsiMethod method : mostDerivedInherited(aClass)) {
            if (!ClassTraits.isCompiled(method.getContainingClass())) {
                inherited.increment();
                available.increment();
            }
        }
        countInheritedStatics(aClass);
    }

    // The inherited instance methods visible on the class, keeping for each signature the most-derived versions: a
    // method is dropped when the class declares its signature or a subtype of its owner declares it too. Two versions
    // whose owners are unrelated (a superclass and an interface it does not implement) are both kept. A method of the
    // class that its language generated hides too; an inherited one is left out after the most-derived are chosen
    private static List<PsiMethod> mostDerivedInherited(PsiClass aClass) {
        final Set<MethodSignature> ownSignatures = MethodSignatureUtil.createErasedMethodSignatureSet();
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (!method.isConstructor()) {
                ownSignatures.add(method.getSignature(PsiSubstitutor.EMPTY));
            }
        }
        for (final PsiMethod method : aClass.getMethods()) {
            if (!method.isConstructor() && ClassMembers.isGenerated(method)) {
                ownSignatures.add(method.getSignature(PsiSubstitutor.EMPTY));
            }
        }
        final Map<MethodSignature, Set<PsiMethod>> bySignature = MethodSignatureUtil.createErasedMethodSignatureMap();
        for (final Pair<PsiMethod, PsiSubstitutor> pair : aClass.getAllMethodsAndTheirSubstitutors()) {
            final PsiMethod method = pair.getFirst();
            final PsiClass owner = method.getContainingClass();
            if (owner == null || owner.equals(aClass) || method.isConstructor()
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
            for (final PsiMethod method : versions) {
                if (versions.stream().noneMatch(other -> other != method
                        && other.getContainingClass().isInheritor(method.getContainingClass(), true))
                        && !ClassMembers.isGenerated(method)) {
                    result.add(method);
                }
            }
        }
        return result;
    }

    // The static methods of the superclasses are inherited too (mostDerivedInherited leaves them out): those of the
    // ancestor classes whose source is in the project, if their access lets the class inherit them. A static method is
    // hidden, not overridden, so one with the same signature in the class or a nearer ancestor does not remove it
    private void countInheritedStatics(PsiClass aClass) {
        final Set<PsiClass> visited = new HashSet<>();
        for (PsiClass ancestor = aClass.getSuperClass(); ancestor != null && !ClassTraits.isCompiled(ancestor)
                && visited.add(ancestor); ancestor = ancestor.getSuperClass()) {
            for (final PsiMethod method : ClassMembers.declaredMethods(ancestor)) {
                if (method.hasModifierProperty(PsiModifier.STATIC)
                        && ClassMembers.isInherited(method, aClass)) {
                    inherited.increment();
                    available.increment();
                }
            }
        }
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), inherited.get(), available.get());
    }
}
