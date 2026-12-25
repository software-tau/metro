package stau.metro.export;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import java.util.List;

import static stau.metro.testutil.Languages.spanish;

/// The texts for people of the issues: the values and the thresholds of the messages, which the Markdown summary of the
/// command has too.
public class HotSpotIssuesTest extends BasePlatformTestCase {

    private static final Metric CYCLOMATIC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric INDEX = MethodMetrics.MAINTAINABILITY_INDEX;
    private static final Metric AVERAGE = ClassMetrics.AVERAGE_OPERATION_COMPLEXITY;
    private static final Metric JAVADOCED = ClassMetrics.PERCENT_METHODS_JAVADOCED;

    private static Crossing crossing(Metric metric, double value, Side side, double limit) {
        final Limit crossed = new Limit(side, ThresholdLevel.WARNING, limit, Source.PROFILE);
        return new Crossing(metric, value, crossed, Severity.WARNING, Crossing.excess(value, crossed));
    }

    private static void assertTexts(String value, String limit, Crossing crossing) {
        assertEquals(value, HotSpotIssues.value(crossing));
        assertEquals(limit, HotSpotIssues.limit(crossing));
    }

    public void testAValueHasTwoDecimalsAtMost() {
        assertTexts("14.24", "20", crossing(INDEX, 14.241420267669056, Side.BELOW, 20));
        assertTexts("3.33", "3.1", crossing(AVERAGE, 10.0 / 3, Side.ABOVE, 3.1));
        assertTexts("12.5", "10", crossing(AVERAGE, 12.5, Side.ABOVE, 10));
        assertTexts("31", "20", crossing(CYCLOMATIC, 31, Side.ABOVE, 20));
        assertTexts("4", "3.1", crossing(AVERAGE, 4, Side.ABOVE, 3.1));
        assertTexts("33.33%", "50%", crossing(JAVADOCED, 1.0 / 3, Side.BELOW, 0.5));
        // the same in every language
        assertEquals("14.24", spanish(() -> HotSpotIssues.value(crossing(INDEX, 14.241420267669056, Side.BELOW, 20))));
    }

    // "20 is above 20" would contradict itself: the value has the decimals that show it beyond the threshold
    public void testAValueThatRoundsToItsThresholdHasTheDecimalsThatTellThemApart() {
        assertTexts("20.004", "20", crossing(AVERAGE, 20.004, Side.ABOVE, 20));
        assertTexts("20.0001", "20", crossing(AVERAGE, 20.000123, Side.ABOVE, 20));
        assertTexts("19.998", "20", crossing(INDEX, 19.998291746501823, Side.BELOW, 20));
        assertTexts("3.104", "3.1", crossing(AVERAGE, 3.104, Side.ABOVE, 3.1));
        // rounded to two decimals it would be below the threshold it is above
        assertTexts("20.045", "20.0441", crossing(AVERAGE, 20.0446, Side.ABOVE, 20.0441));
        assertTexts("49.999%", "50%", crossing(JAVADOCED, 0.49999, Side.BELOW, 0.5));
    }

    // The digits of the percentage that the user typed, not those that dividing it by 100 leaves
    public void testAThresholdHasTheDecimalsOfTheProfile() {
        assertTexts("5%", "12.345%", crossing(JAVADOCED, 0.05, Side.BELOW, 12.345 / 100));
        assertTexts("0.1%", "0.28%", crossing(JAVADOCED, 0.001, Side.BELOW, 0.28 / 100));
        assertTexts("9", "8.125", crossing(AVERAGE, 9, Side.ABOVE, 8.125));
    }

    // The results table shows it as >10⁹
    public void testAValueThatSaturatesIsMoreThanItsLimit() {
        assertTexts("more than 1000000000", "1000",
                crossing(MethodMetrics.NPATH_COMPLEXITY, 1_000_000_000, Side.ABOVE, 1000));
        assertTexts("999999999", "1000", crossing(MethodMetrics.NPATH_COMPLEXITY, 999_999_999, Side.ABOVE, 1000));
        // a metric that does not saturate
        assertTexts("1000000000", "1000", crossing(CYCLOMATIC, 1_000_000_000, Side.ABOVE, 1000));
    }

    public void testAValueThatIsNotFiniteHasItsName() {
        assertTexts("Infinity", "20", crossing(AVERAGE, Double.POSITIVE_INFINITY, Side.ABOVE, 20));
    }

    // The message is not part of what identifies an issue
    public void testTheMessageOfAnIssue() {
        final MetricInstance index = new MetricInstance(INDEX);
        index.setEnabled(true);
        index.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(20));
        index.setThreshold(Side.BELOW, ThresholdLevel.ERROR, new ThresholdSetting.Custom(10));
        final MetricInstance paths = new MetricInstance(MethodMetrics.NPATH_COMPLEXITY);
        paths.setEnabled(true);
        paths.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(200));
        paths.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(1000));
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(INDEX, "p.Big.broken()", 14.241420267669056);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.NPATH_COMPLEXITY, "p.Big.broken()", 1e9);

        final HotSpotIssues issues = HotSpotIssues.of(run, new MetricsProfile("Gate", List.of(index, paths)),
                Acceptances.NONE, (level, element) -> new SourceLocation("Big.java", 1, 2));

        assertEquals(List.of("p.Big.broken(): NPath Complexity (NPath) is more than 1000000000, above the error "
                        + "threshold of 1000.",
                "p.Big.broken(): Maintainability Index (MI) is 14.24, below the warning threshold of 20."),
                issues.issues().stream().map(issue -> HotSpotIssues.message(issue, issues.ruleOf(issue))).toList());
        assertEquals(List.of("method.npath|Method|p.Big.broken()", "method.mi|Method|p.Big.broken()"),
                issues.issues().stream().map(HotSpotIssues.Issue::identity).toList());
    }
}
