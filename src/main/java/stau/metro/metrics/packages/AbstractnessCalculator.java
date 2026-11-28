package stau.metro.metrics.packages;

import com.intellij.psi.PsiPackage;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;

class AbstractnessCalculator extends AbstractPackageCouplingCalculator {

    public AbstractnessCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected void postPackage(ResultSink sink, PsiPackage aPackage, int numClasses, int numAbstractClasses,
                               int afferentCoupling, int efferentCoupling) {
        sink.record(metric, aPackage, numAbstractClasses, numClasses);
    }
}
