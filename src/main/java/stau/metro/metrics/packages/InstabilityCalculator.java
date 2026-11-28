package stau.metro.metrics.packages;

import com.intellij.psi.PsiPackage;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;

class InstabilityCalculator extends AbstractPackageCouplingCalculator {

    public InstabilityCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected void postPackage(ResultSink sink, PsiPackage aPackage, int numClasses, int numAbstractClasses,
                               int afferentCoupling, int efferentCoupling) {
        if (efferentCoupling + afferentCoupling == 0) {
            return; // no coupling to other project packages: instability is undefined
        }
        sink.record(metric, aPackage, efferentCoupling, efferentCoupling + afferentCoupling);
    }
}
