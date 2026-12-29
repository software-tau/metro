package stau.metro.testutil;

import com.intellij.psi.PsiElement;
import org.junit.Assert;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.breakdown.MetricGroups;
import stau.metro.breakdown.ValueDetail;
import stau.metro.core.Metric;

/// Also checks that the detail of a value ([ValueDetail]) adds up to it, whether it is told in parts or in groups, so that
/// every test that computes one of those metrics does, with all its code.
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
        if (!ValueDetail.supports(metric)) {
            return;
        }
        if (ValueDetail.of(metric, (PsiElement) element) instanceof MetricGroups groups) {
            checkGroups(metric.getId() + " of " + ((PsiElement) element).getText(), groups, value);
            return;
        }
        final MetricBreakdown breakdown = MetricBreakdown.of(metric, (PsiElement) element);
        final String what = metric.getId() + " of " + ((PsiElement) element).getText();
        Assert.assertNotNull("no parts for " + what, breakdown);
        Assert.assertEquals(what, value, breakdown.value(), 0.0);
        Assert.assertEquals("the parts of " + what + ": " + breakdown.parts(), value,
                breakdown.parts().stream().mapToInt(MetricBreakdown.Part::amount).sum(), 0.0);
    }

    private static void checkGroups(String what, MetricGroups groups, double value) {
        Assert.assertEquals(what, value, groups.value(), 0.0);
        Assert.assertEquals("the groups of " + what + ": " + groups.rows(), value,
                groups.rows().stream().mapToInt(MetricGroups.Row::amount).sum(), 0.0);
        groups.rows().forEach(row -> checkRow(what, row));
    }

    // A row has a name, and goes somewhere or has others below
    private static void checkRow(String what, MetricGroups.Row row) {
        Assert.assertFalse(row + " of " + what, row.text().isBlank() || row.text().startsWith("("));
        Assert.assertEquals(row + " of " + what, row.rows().isEmpty() && row.later() == null, row.place() != null);
        row.rows().forEach(below -> checkRow(what, below));
    }
}
