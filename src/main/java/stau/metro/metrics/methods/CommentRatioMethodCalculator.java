package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.LineCounts;

class CommentRatioMethodCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        final int lines = LineCounts.countLines(method);
        if (lines == 0) {
            out.value(0);
        } else {
            out.ratio(LineCounts.countCommentLines(method), lines);
        }
    }
}
