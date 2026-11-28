package stau.metro.metrics.packages;

import com.intellij.psi.PsiPackage;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;

class DistanceCalculator extends AbstractPackageCouplingCalculator {

    public DistanceCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected void postPackage(ResultSink sink, PsiPackage aPackage, int numClasses, int numAbstractClasses,
                               int afferentCoupling, int efferentCoupling) {
        if (efferentCoupling + afferentCoupling == 0) {
            return; // no coupling to other project packages: instability, and so distance, is undefined
        }
        final double instability = (double) efferentCoupling / (efferentCoupling + afferentCoupling);
        final double abstractness = (double) numAbstractClasses / numClasses;
        sink.record(metric, aPackage, Math.abs(1.0 - instability - abstractness));
    }
}
