package stau.metro.metrics.methods;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiStatement;
import com.intellij.psi.PsiSwitchLabelStatement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.CyclomaticComplexity;
import stau.metro.metrics.psi.MethodTraits;
import stau.metro.metrics.psi.PsiTreeWalk;

import java.util.HashSet;
import java.util.Set;

/// The cyclomatic complexity of a method without the decisions that reduce, which depends on whether some of their
/// parts hold an element that keeps them: for essential complexity (ev) a jump, for design complexity (iv) a call.
abstract class AbstractComplexityCalculator implements MethodMeasure {

    /// The elements of a method that hold one that keeps a decision, or are one, found in a single walk so that the
    /// question about each decision does not walk what is inside it.
    protected static final class Holders {

        private final Set<PsiElement> elements = new HashSet<>();

        /// Whether the element holds, at any depth, or is an element that keeps a decision; `null` does not.
        boolean contain(final @Nullable PsiElement element) {
            return elements.contains(element);
        }

        /// Whether a statement of the branch of a classic label does: those up to the next label.
        boolean containBranchOf(final @NotNull PsiSwitchLabelStatement label) {
            for (PsiStatement next = PsiTreeUtil.getNextSiblingOfType(label, PsiStatement.class);
                 next != null && !(next instanceof PsiSwitchLabelStatement);
                 next = PsiTreeUtil.getNextSiblingOfType(next, PsiStatement.class)) {
                if (contain(next)) {
                    return true;
                }
            }
            return false;
        }
    }

    /// Whether the element keeps the decisions that hold it.
    protected abstract boolean keepsDecisions(@NotNull PsiElement element);

    /// Whether what is inside the element does not belong to the decisions around it; `false` by default.
    protected boolean isApart(final @NotNull PsiElement element) {
        return false;
    }

    /// Whether the decision reduces, so that it does not count.
    protected abstract boolean isReducible(@NotNull PsiElement decision, @NotNull Holders holders);

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        if (!MethodTraits.isAbstract(method)) {
            final Holders holders = holdersIn(method);
            out.value(CyclomaticComplexity.calculate(method, decision -> !isReducible(decision, holders)));
        }
    }

    // A walk without recursion, so that a deep tree (a chain of thousands of calls) does not overflow the stack. Each
    // element found marks those around it up to the first already marked, so no element is marked twice
    private Holders holdersIn(final PsiMethod method) {
        final Holders holders = new Holders();
        PsiTreeWalk.walk(method, element -> {
            if (keepsDecisions(element)) {
                PsiElement holder = element;
                while (!isApart(holder) && holders.elements.add(holder) && holder != method) {
                    holder = holder.getParent();
                }
            }
            return true;
        });
        return holders;
    }
}
