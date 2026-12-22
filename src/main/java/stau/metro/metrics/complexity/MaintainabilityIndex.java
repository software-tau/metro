package stau.metro.metrics.complexity;

import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.LineCounts;

/// The maintainability index of a method, in the normalized form from 0 to 100 (Oman and Hagemeister, 1992, as
/// Visual Studio shows it): `MAX(0, (171 - 5.2 ln V - 0.23 G - 16.2 ln LOC) × 100 / 171)`, with `V` the Halstead
/// volume of the method, `G` its cyclomatic complexity and `LOC` its lines of code. A volume or a number of lines
/// below 1 counts as 1, so that its logarithm is 0 and not a negative or infinite value.
public final class MaintainabilityIndex {

    private MaintainabilityIndex() {
    }

    /// The index of a method with that Halstead volume, cyclomatic complexity and lines of code.
    public static double of(double volume, int cyclomaticComplexity, int lines) {
        final double index = (171 - 5.2 * logarithm(volume) - 0.23 * cyclomaticComplexity - 16.2 * logarithm(lines))
                * 100 / 171;
        return Math.max(0, index);
    }

    /// The index of the Java method: its Halstead volume from the counts that the Halstead measures share
    /// ([FileHalstead]), its cyclomatic complexity with every decision ([CyclomaticComplexity]) and its lines
    /// ([LineCounts#countLines]), as `method.halstead-volume`, `method.cc` and `method.loc` give them. Computed once
    /// per method while its file is in progress, for the method metric and the class metrics that read it.
    public static double ofMethod(@NotNull PsiMethod method, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, Index.class,
                m -> new Index(of(FileHalstead.ofMethod(m, context).getVolume(),
                        CyclomaticComplexity.ofMethod(m, context), LineCounts.countLines(m)))).value();
    }

    // The type of the values in the cache of the run
    private record Index(double value) {
    }

    // StrictMath, as in the Halstead volume: the same last digit on every processor
    private static double logarithm(double value) {
        return value < 1 ? 0 : StrictMath.log(value);
    }
}
