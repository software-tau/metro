package stau.metro.metrics.methods;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.LineCounts;

class TrueCommentRatioMethodCalculator implements MethodMeasure {

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        final int lines = LineCounts.countLines(method);
        final int commentLines = context.get(CurrentFileCache.INPUT).commentOnlyLines(method);
        out.ratio(commentLines, lines - commentLines);
    }
}
