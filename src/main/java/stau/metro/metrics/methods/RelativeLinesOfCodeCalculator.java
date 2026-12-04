package stau.metro.metrics.methods;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.FileInProgress;
import stau.metro.metrics.psi.LineCounts;

import java.util.HashMap;
import java.util.Map;

class RelativeLinesOfCodeCalculator implements MethodMeasure {

    // the lines of each class of the file in progress without those of its nested classes (as the class metric Lines of
    // code counts them), so that they are counted once per class and not per method
    private final Map<PsiClass, Integer> classLines = new HashMap<>();
    private final FileInProgress currentFile = new FileInProgress();

    @Override
    public void measure(@NotNull PsiMethod method, @NotNull RunContext context, @NotNull Measurement out) {
        final PsiClass containingClass = method.getContainingClass();
        if (containingClass == null) {
            return;
        }
        final int numMethodLines = LineCounts.countLines(method);
        if (currentFile.enter(method.getContainingFile())) {
            // only the PSI of the file in progress is kept, and only while PSI does not change
            classLines.clear();
        }
        final int numClassLines = classLines.computeIfAbsent(containingClass, LineCounts::countLinesWithoutInnerClasses);
        if (numClassLines <= 0) {
            // no lines of its own to divide by: the cell stays empty
            return;
        }
        out.ratio(numMethodLines, numClassLines);
    }
}
