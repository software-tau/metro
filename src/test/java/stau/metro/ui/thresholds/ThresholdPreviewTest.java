package stau.metro.ui.thresholds;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.run.MetricsResult;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartSource;
import stau.metro.ui.results.ChartsProvider;
import stau.metro.ui.results.EvolutionData;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/// The counts and the histogram of the threshold editor: what the thresholds would flag in the whole run.
public class ThresholdPreviewTest extends BasePlatformTestCase {

    /// A charts provider that draws nothing and remembers what it was asked to draw
    private static final class RecordingCharts implements ChartsProvider {

        final List<ChartData> histograms = new ArrayList<>();

        @Override
        public boolean hasCharts(@NotNull Metric metric, boolean hasSnapshot) {
            return true;
        }

        @Override
        public @NotNull DialogWrapper createDialog(@NotNull Project project, @NotNull ChartSource source,
                                                   @NotNull Predicate<String> navigator) {
            throw new UnsupportedOperationException();
        }

        @Override
        public @NotNull JComponent createHistogram(@NotNull ChartData data, @NotNull Disposable parent) {
            histograms.add(data);
            return new JPanel();
        }

        @Override
        public @NotNull DialogWrapper createHotSpotEvolutionDialog(@NotNull Project project,
                                                                   @NotNull HotSpotTrend trend) {
            throw new UnsupportedOperationException();
        }

        @Override
        public @NotNull DialogWrapper createEvolutionDialog(@NotNull Project project, @NotNull EvolutionData data) {
            throw new UnsupportedOperationException();
        }

        ChartData last() {
            return histograms.get(histograms.size() - 1);
        }
    }

    private static MetricInstance cyclomatic() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        instance.setEnabled(true);
        return instance;
    }

    // 3 of the 6 methods are over 10, the reference warning of cyclomatic complexity; 1 of them is over 20, the error
    private static MetricsResult wholeRun() {
        final MetricsResult run = new MetricsResult();
        final double[] values = {1, 2, 5, 12, 15, 25};
        for (int i = 0; i < values.length; i++) {
            run.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m" + i + "()", values[i]);
        }
        return run;
    }

    private ThresholdEditorPanel editor(MetricsResult run, MetricInstance instance) {
        final ThresholdEditorPanel editor = new ThresholdEditorPanel(() -> {
        }, run, getTestRootDisposable());
        editor.setMetricInstance(instance, true);
        return editor;
    }

    public void testCountsTheElementsBeyondTheWarningAndTheError() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ThresholdPreview preview = editor(wholeRun(), cyclomatic()).preview();

            assertEquals("3 of 6 elements are beyond the warning threshold", preview.warningCountText());
            assertEquals("1 of 6 elements is beyond the error threshold", preview.errorCountText());
            return null;
        });
    }

    public void testTheCountsAreInSpanishToo() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final ThresholdPreview preview = editor(wholeRun(), cyclomatic()).preview();

            assertEquals("3 de 6 elementos rebasan el umbral de aviso", preview.warningCountText());
            assertEquals("1 de 6 elementos rebasa el umbral de error", preview.errorCountText());
            return null;
        });
    }

    public void testTheCountsFollowWhatIsTyped() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ThresholdEditorPanel editor = editor(wholeRun(), cyclomatic());
            final ThresholdPreview preview = editor.preview();
            editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
            assertEquals("3 of 6 elements are beyond the warning threshold", preview.warningCountText());

            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("4");
            assertEquals("4 of 6 elements are beyond the warning threshold", preview.warningCountText());
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("1");
            assertEquals("5 of 6 elements are beyond the warning threshold", preview.warningCountText());

            // A text that is not a number leaves the last valid value
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("1x");
            assertEquals("5 of 6 elements are beyond the warning threshold", preview.warningCountText());

            editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.OFF);
            assertEquals("There is no error threshold", preview.errorCountText());
            editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.OFF);
            assertEquals("There is no warning threshold", preview.warningCountText());
            return null;
        });
    }

    public void testARatioIsCountedWithItsThresholdInPercentages() {
        final MetricsResult run = new MetricsResult();
        run.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "A", 1, 10);
        run.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "B", 6, 10);
        run.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "C", 9, 10);
        final MetricInstance instance = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        instance.setEnabled(true);
        final ThresholdEditorPanel editor = editor(run, instance);
        editor.modeBox(Side.BELOW, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);

        editor.valueField(Side.BELOW, ThresholdLevel.WARNING).setText("50");

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("1 of 3 elements is beyond the warning threshold", editor.preview().warningCountText());
            return null;
        });
    }

    /// The sentence was on one line and set the minimum width of the panel, which in Metrics Profiles squeezed the tree
    /// of metrics to a sliver
    public void testWithoutARunTheSentenceWrapsInsteadOfWideningThePanel() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ThresholdPreview preview = editor(null, cyclomatic()).preview();
            final int oneLine = new javax.swing.JLabel(preview.holeText()).getPreferredSize().width;

            assertTrue(preview.getMinimumSize().width + " < " + oneLine,
                    preview.getMinimumSize().width < oneLine / 2);
            return null;
        });
    }

    public void testWithoutARunTheSpaceOfTheHistogramSaysSo() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ThresholdPreview preview = editor(null, cyclomatic()).preview();

            assertNull(preview.warningCountText());
            assertNull(preview.errorCountText());
            assertTrue(preview.holeText(), preview.holeText().startsWith("The number of elements beyond each threshold is not shown here."));
            assertFalse(preview.isHistogramShown());
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final ThresholdPreview preview = editor(null, cyclomatic()).preview();

            assertTrue(preview.holeText(), preview.holeText().startsWith("Aquí no se muestra cuántos elementos rebasan cada umbral."));
            return null;
        });
    }

    public void testARunWithoutTheMetricSaysSo() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricsResult run = new MetricsResult();
            run.postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3);
            final ThresholdPreview preview = editor(run, cyclomatic()).preview();

            assertNull(preview.warningCountText());
            assertEquals("The results have no values of this metric.", preview.holeText());
            return null;
        });
    }

    public void testTheHistogramGetsTheWholeRunAndTheLimitsOfTheEdit() {
        final RecordingCharts charts = new RecordingCharts();
        ExtensionTestUtil.maskExtensions(ChartsProvider.EP_NAME, List.of(charts), getTestRootDisposable());
        final ThresholdEditorPanel editor = editor(wholeRun(), cyclomatic());
        final ThresholdPreview preview = editor.preview();
        assertTrue(preview.isHistogramShown());
        assertEquals(6, charts.last().valued().size());
        assertEquals(List.of(10.0, 20.0), charts.last().limits().stream().map(Limit::value).toList());

        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("4");
        preview.flushHistogram();

        assertEquals(6, charts.last().valued().size());
        assertEquals(List.of(4.0, 20.0), charts.last().limits().stream().map(Limit::value).toList());
        // The zone of each value follows the lines: 5, 12 and 15 are in warning, 25 in error
        assertEquals(3, charts.last().elements().stream().filter(e -> e.currentZone() == Severity.WARNING).count());
        assertEquals(1, charts.last().elements().stream().filter(e -> e.currentZone() == Severity.ERROR).count());
    }

    public void testTheValuesOfAMetricAreCollectedOnceForItsEdits() {
        final RecordingCharts charts = new RecordingCharts();
        ExtensionTestUtil.maskExtensions(ChartsProvider.EP_NAME, List.of(charts), getTestRootDisposable());
        final int[] collected = {0};
        final MetricsResult run = new MetricsResult() {
            @Override
            public Map<String, Double> getValuesByElement(@NotNull Metric metric) {
                collected[0]++;
                return super.getValuesByElement(metric);
            }
        };
        wholeRun().getValuesByElement(MethodMetrics.CYCLOMATIC_COMPLEXITY).forEach(
                (method, value) -> run.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, method, value));
        final MetricInstance instance = cyclomatic();
        final ThresholdEditorPanel editor = editor(run, instance);
        final int shown = collected[0];

        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        for (String text : List.of("4", "40", "4")) {
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText(text);
        }
        editor.preview().flushHistogram();

        assertEquals("while the metric is the same", shown, collected[0]);
        assertEquals(1, shown);
        assertEquals(6, charts.last().valued().size());
    }

    public void testWithoutChartsTheCountsStayAndThereIsNoHistogram() {
        ExtensionTestUtil.maskExtensions(ChartsProvider.EP_NAME, List.of(), getTestRootDisposable());
        assertNull(ChartsProvider.getInstance());
        final ThresholdEditorPanel editor = editor(wholeRun(), cyclomatic());
        final ThresholdPreview preview = editor.preview();

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("3 of 6 elements are beyond the warning threshold", preview.warningCountText());
            return null;
        });
        assertFalse(preview.isHistogramShown());
        assertNull(preview.holeText());
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("4");
        assertTrue(preview.warningCountText(), preview.warningCountText().startsWith("4 of 6"));
    }

    public void testTheHistogramOfTheChartsOfTheIdeIsDrawn() {
        assertNotNull(ChartsProvider.getInstance());
        final ThresholdPreview preview = editor(wholeRun(), cyclomatic()).preview();

        assertTrue(preview.isHistogramShown());
    }
}
