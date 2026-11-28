package stau.metro.metrics.methods;

import com.intellij.psi.PsiElement;

/// McCabe's complexity with every decision: none of them reduces.
class CyclomaticComplexityCalculator extends AbstractComplexityCalculator {

    @Override
    public boolean isReducible(final PsiElement element) {
        return false;
    }
}
