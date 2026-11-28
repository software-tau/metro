package stau.metro.metrics.methods;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.MethodTraits;

import java.util.HashSet;
import java.util.Set;

/// The distinct exception types that the `catch` clauses of the method catch; each alternative of a multi-catch is
/// a type of its own.
class NumExceptionsCaughtCalculator implements MethodMeasure {

    @Override
    public void measure(final @NotNull PsiMethod method, final @NotNull RunContext context, final @NotNull Measurement out) {
        if (MethodTraits.isAbstract(method)) {
            return;
        }
        final Visitor visitor = new Visitor();
        method.accept(visitor);
        out.value(visitor.types.size());
    }

    private static final class Visitor extends JavaRecursiveElementWalkingVisitor {

        private final Set<String> types = new HashSet<>();

        @Override
        public void visitCatchSection(final @NotNull PsiCatchSection section) {
            final PsiParameter parameter = section.getParameter();
            if (parameter != null) {
                if (parameter.getType() instanceof PsiDisjunctionType disjunction) {
                    for (final PsiType type : disjunction.getDisjunctions()) {
                        types.add(type.getCanonicalText());
                    }
                } else {
                    types.add(parameter.getType().getCanonicalText());
                }
            }
            super.visitCatchSection(section);
        }
    }
}
