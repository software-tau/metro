package stau.metro.testutil;

import com.intellij.psi.PsiElement;
import org.junit.Assert;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.core.Metric;

/// Also checks that the parts of a value that is told in parts ([MetricBreakdown]) add up to it, so that every test that
/// computes one of those metrics does, with all its code.
public final class PartsCheckingResultSink extends RecordingResultSink {

    @Override
    public void record(Metric metric, Object element, double value) {
        super.record(metric, element, value);
        checkParts(metric, element, value);
    }

    @Override
    public void record(Metric metric, String key, PsiElement element, double numerator, double denominator) {
        super.record(metric, key, element, numerator, denominator);
        checkParts(metric, element, getValues().get(key));
    }

    private static void checkParts(Metric metric, Object element, double value) {
        if (!MetricBreakdown.supports(metric)) {
            return;
        }
        final MetricBreakdown breakdown = MetricBreakdown.of(metric, (PsiElement) element);
        final String what = metric.getId() + " of " + ((PsiElement) element).getText();
        Assert.assertNotNull("no parts for " + what, breakdown);
        Assert.assertEquals(what, value, breakdown.value(), 0.0);
        Assert.assertEquals("the parts of " + what + ": " + breakdown.parts(), value,
                breakdown.parts().stream().mapToInt(MetricBreakdown.Part::amount).sum(), 0.0);
    }
}
