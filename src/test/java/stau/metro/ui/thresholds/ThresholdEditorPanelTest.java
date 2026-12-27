package stau.metro.ui.thresholds;

import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.JBTextField;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;

import java.util.List;
import java.util.Locale;

public class ThresholdEditorPanelTest extends BasePlatformTestCase {

    private int changes;

    private ThresholdEditorPanel editor(MetricInstance instance) {
        final ThresholdEditorPanel editor = new ThresholdEditorPanel(() -> changes++);
        editor.setMetricInstance(instance, true);
        return editor;
    }

    private static MetricInstance cyclomatic() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        instance.setEnabled(true);
        return instance;
    }

    public void testControlsHaveAccessibleNames() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ThresholdEditorPanel editor = editor(cyclomatic());
            assertEquals("Warning, Above, mode",
                    editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).getAccessibleContext().getAccessibleName());
            assertEquals("Error, Below, value",
                    editor.valueField(Side.BELOW, ThresholdLevel.ERROR).getAccessibleContext().getAccessibleName());
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final ThresholdEditorPanel editor = editor(cyclomatic());
            assertEquals("Aviso, Por encima, modo",
                    editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).getAccessibleContext().getAccessibleName());
            assertEquals("Error, Por debajo, valor",
                    editor.valueField(Side.BELOW, ThresholdLevel.ERROR).getAccessibleContext().getAccessibleName());
            return null;
        });
    }

    // The fields did not say which metric they were of
    public void testTheEditorNamesItsMetric() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ThresholdEditorPanel editor = editor(cyclomatic());
            assertEquals("Thresholds of Cyclomatic Complexity (v(G))", editor.metricNameText());
            assertTrue("a long name does not widen the editor", editor.getPreferredSize().width
                    == editor(new MetricInstance(ClassMetrics.LACK_OF_COHESION_OF_METHODS)).getPreferredSize().width);
            editor.setMetricInstance(null, false);
            assertEquals("", editor.metricNameText());
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("Umbrales de Complejidad ciclomática (v(G))", editor(cyclomatic()).metricNameText());
            return null;
        });
    }

    public void testShowsReferenceValuesOfInheritedThresholds() {
        final ThresholdEditorPanel editor = editor(cyclomatic());

        assertEquals(ThresholdEditorPanel.Mode.REFERENCE,
                editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).getSelectedItem());
        assertEquals("10", editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getText());
        assertFalse(editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).isEnabled());
        assertEquals("20", editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getText());
        assertEquals("—", editor.valueField(Side.BELOW, ThresholdLevel.WARNING).getText());
        assertEquals(0, changes);
    }

    public void testCustomValueIsWrittenToTheInstance() {
        final MetricInstance instance = cyclomatic();
        final ThresholdEditorPanel editor = editor(instance);

        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        assertEquals(new ThresholdSetting.Custom(10), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertTrue(editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).isEnabled());

        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12");
        assertEquals(new ThresholdSetting.Custom(12), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertTrue(changes > 0);
    }

    public void testOffAndReferenceModes() {
        final MetricInstance instance = cyclomatic();
        final ThresholdEditorPanel editor = editor(instance);

        editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.OFF);
        assertEquals(ThresholdSetting.OFF, instance.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
        assertEquals("", editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getText());
        assertFalse(editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).isEnabled());

        editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.REFERENCE);
        assertEquals(ThresholdSetting.INHERIT, instance.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
        assertEquals("20", editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getText());
    }

    public void testWarnsWhenTheErrorComesFirst() {
        final MetricInstance instance = cyclomatic();
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(25));
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(20));
        final ThresholdEditorPanel editor = editor(instance);
        assertTrue(editor.isIncoherenceShown());

        editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.REFERENCE);
        assertFalse(editor.isIncoherenceShown());
    }

    // MTR-59: the reference of cyclomatic complexity is above 10 (warning) and above 20 (error)
    public void testInheritedErrorBelowAnOwnWarningIsShownAsNotApplied() {
        final MetricInstance instance = cyclomatic();
        final ThresholdEditorPanel editor = editor(instance);
        assertEquals("20", editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getText());
        assertNull(editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getToolTipText());

        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("50");

        assertEquals(ThresholdEditorPanel.Mode.REFERENCE,
                editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).getSelectedItem());
        assertEquals("—", editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getText());
        assertEquals(MetroBundle.message("threshold.editor.reference.discarded", "20"),
                editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getToolTipText());
        assertFalse(editor.isIncoherenceShown());
        assertNull(editor.validateThresholds());
        assertEquals(new ThresholdSetting.Custom(50), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals(ThresholdSetting.INHERIT, instance.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));

        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("15");
        assertEquals("20", editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getText());
        assertNull(editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getToolTipText());
    }

    public void testInheritedWarningAboveAnOwnErrorIsShownAsNotApplied() {
        final ThresholdEditorPanel editor = editor(cyclomatic());

        editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).setText("5");

        assertEquals("—", editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getText());
        assertNotNull(editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getToolTipText());
        assertFalse(editor.isIncoherenceShown());
    }

    // The tooltip of a disabled field is not enough: the metric is left without its error, and a line says it
    public void testALineSaysWhichReferenceIsNotAppliedAndWhatIsLeft() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricInstance instance = cyclomatic();
            final ThresholdEditorPanel editor = editor(instance);
            assertNull(editor.discardedText());

            editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
            assertNull(editor.discardedText());
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("50");
            assertEquals("The reference error threshold (20) is not applied, because it contradicts your warning "
                    + "threshold. This metric has no error threshold now.", editor.discardedText());
            assertNull("it blocks nothing", editor.validateThresholds());

            // An error of its own on the other side: the metric does have an error threshold
            editor.modeBox(Side.BELOW, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
            assertEquals("The reference error threshold (20) is not applied, because it contradicts your warning "
                    + "threshold.", editor.discardedText());

            editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.REFERENCE);
            assertNull(editor.discardedText());
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final ThresholdEditorPanel editor = editor(cyclomatic());
            editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
            editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).setText("5");
            assertEquals("El umbral de aviso de referencia (10) no se aplica, porque contradice tu umbral de error."
                    + " La métrica queda sin umbral de aviso.", editor.discardedText());
            return null;
        });
    }

    public void testTheLineOfTheReferenceNotAppliedFollowsTheMetricShown() {
        final MetricInstance instance = cyclomatic();
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        final ThresholdEditorPanel editor = editor(instance);
        assertNotNull(editor.discardedText());

        editor.setMetricInstance(cyclomatic(), true);
        assertNull(editor.discardedText());
        // Nothing to choose in a profile that cannot be edited
        editor.setMetricInstance(instance, false);
        assertNull(editor.discardedText());
        editor.setMetricInstance(null, false);
        assertNull(editor.discardedText());
    }

    public void testTheModesSayWhatTheyAreAndADashSaysHowToSetAThreshold() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ThresholdEditorPanel editor = editor(cyclomatic());
            for (Side side : Side.values()) {
                for (ThresholdLevel level : ThresholdLevel.values()) {
                    assertEquals("Reference: the threshold that Stau Metro recommends. Custom: your own. Off: no "
                            + "threshold.", editor.modeBox(side, level).getToolTipText());
                }
            }
            assertEquals("This metric has no reference threshold here. Choose Custom to set one.",
                    editor.valueField(Side.BELOW, ThresholdLevel.WARNING).getToolTipText());

            editor.setMetricInstance(cyclomatic(), false);
            assertNull(editor.valueField(Side.BELOW, ThresholdLevel.WARNING).getToolTipText());
            return null;
        });
    }

    // Choosing Custom and typing is enough: what is typed replaces the value it starts from
    public void testChoosingCustomSelectsTheValue() {
        final ThresholdEditorPanel editor = editor(cyclomatic());
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        assertEquals("10", editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getSelectedText());
    }

    public void testTheLockedReasonStandsInThePlaceOfThePreview() {
        final ThresholdEditorPanel editor = editor(cyclomatic());
        editor.setLockedReason(metric -> metric.isEnabled() ? null : "not checked");
        final MetricInstance unchecked = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);

        editor.setMetricInstance(unchecked, false);
        assertEquals("not checked", editor.preview().holeText());
        editor.setMetricInstance(cyclomatic(), false);
        assertEquals(MetroBundle.message("threshold.preview.no-run"), editor.preview().holeText());
        editor.setMetricInstance(cyclomatic(), true);
        assertEquals(MetroBundle.message("threshold.preview.no-run"), editor.preview().holeText());
    }

    public void testNotAppliedReferenceIsShownWhenTheMetricIsShownAgain() {
        final MetricInstance instance = cyclomatic();
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        final ThresholdEditorPanel editor = editor(instance);

        assertEquals("—", editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getText());
        editor.setMetricInstance(cyclomatic(), true);
        assertEquals("20", editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getText());
        assertNull(editor.valueField(Side.ABOVE, ThresholdLevel.ERROR).getToolTipText());
    }

    // MTR-44: the reference of cyclomatic complexity is above 10 (warning) and above 20 (error)
    public void testErrorBelowAndWarningAboveThatOverlapBlockAndSayWhy() {
        for (Locale locale : new Locale[]{Locale.ENGLISH, StauLocale.SPANISH}) {
            StauLocale.withOverride(locale, () -> {
                final MetricInstance instance = cyclomatic();
                final ThresholdEditorPanel editor = editor(instance);
                assertNull(editor.validateThresholds());

                editor.modeBox(Side.BELOW, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
                editor.valueField(Side.BELOW, ThresholdLevel.ERROR).setText("20");

                assertTrue(editor.isIncoherenceShown());
                final String message = MetroBundle.message("threshold.editor.incoherent.overlap");
                assertEquals(message, editor.incoherenceText());
                final ValidationInfo info = editor.validateThresholds();
                assertNotNull(locale.toString(), info);
                assertEquals(message, info.message);
                assertEquals(locale.equals(Locale.ENGLISH) ? "Every value would be beyond a threshold"
                        : "Todos los valores quedarían fuera de umbral", message.substring(0, message.indexOf('.')));

                editor.valueField(Side.BELOW, ThresholdLevel.ERROR).setText("5");
                assertFalse(editor.isIncoherenceShown());
                assertNull(editor.validateThresholds());
                return null;
            });
        }
    }

    public void testEachKindOfIncoherenceHasItsOwnMessage() {
        final MetricInstance instance = cyclomatic();
        final ThresholdEditorPanel editor = editor(instance);
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("25");
        assertEquals(MetroBundle.message("threshold.editor.incoherent.above"), editor.incoherenceText());
        assertEquals(MetroBundle.message("threshold.editor.incoherent.above"), editor.validateThresholds().message);

        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("10");
        editor.modeBox(Side.ABOVE, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.REFERENCE);
        editor.modeBox(Side.BELOW, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.modeBox(Side.BELOW, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.BELOW, ThresholdLevel.WARNING).setText("3");
        editor.valueField(Side.BELOW, ThresholdLevel.ERROR).setText("4");
        assertEquals(MetroBundle.message("threshold.editor.incoherent.below"), editor.incoherenceText());
        assertEquals(MetroBundle.message("threshold.editor.incoherent.below"), editor.validateThresholds().message);
    }

    public void testIncoherenceOfAnotherMetricStillBlocksUnlessItIsDisabled() {
        final MetricInstance cyclomatic = cyclomatic();
        final ThresholdEditorPanel editor = editor(cyclomatic);
        editor.modeBox(Side.BELOW, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.BELOW, ThresholdLevel.ERROR).setText("20");
        final MetricInstance cognitive = new MetricInstance(MethodMetrics.COGNITIVE_COMPLEXITY);
        cognitive.setEnabled(true);

        editor.setMetricInstance(cognitive, true);

        assertFalse(editor.isIncoherenceShown());
        final ValidationInfo info = editor.validateThresholds(instance -> null);
        assertNotNull(info);
        assertTrue(info.message, info.message.contains(cyclomatic.getMetric().getAbbreviation()));
        assertNull("the dialog writes it", info.component);
        final ValidationInfo inProfile = editor.validateThresholds(instance -> "Mine");
        assertNotNull(inProfile);
        assertTrue(inProfile.message, inProfile.message.contains("Mine"));
        assertNotNull(editor.validateShownProfile(instance -> null));
        assertNull(editor.validateShownProfile(instance -> "Mine"));

        cyclomatic.setEnabled(false);
        assertNull(editor.validateThresholds());

        cyclomatic.setEnabled(true);
        assertNotNull(editor.validateThresholds());
        editor.discardInvalidValues(List.of(cyclomatic));
        assertNull(editor.validateThresholds());
    }

    public void testFixingTheIncoherenceOfAnotherMetricClearsTheBlock() {
        final MetricInstance cyclomatic = cyclomatic();
        final ThresholdEditorPanel editor = editor(cyclomatic);
        editor.modeBox(Side.BELOW, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.BELOW, ThresholdLevel.ERROR).setText("20");
        editor.setMetricInstance(new MetricInstance(MethodMetrics.COGNITIVE_COMPLEXITY), true);
        assertNotNull(editor.validateThresholds());

        editor.setMetricInstance(cyclomatic, true);
        editor.valueField(Side.BELOW, ThresholdLevel.ERROR).setText("2");
        editor.setMetricInstance(new MetricInstance(MethodMetrics.COGNITIVE_COMPLEXITY), true);

        assertNull(editor.validateThresholds());
    }

    public void testSwitchingMetricDoesNotWriteIntoTheNewOne() {
        final MetricInstance first = cyclomatic();
        final MetricInstance second = new MetricInstance(MethodMetrics.COGNITIVE_COMPLEXITY);
        final ThresholdEditorPanel editor = editor(first);
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("abc");

        editor.setMetricInstance(second, true);

        assertEquals(new ThresholdSetting.Custom(10), first.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        for (Side side : Side.values()) {
            for (ThresholdLevel level : ThresholdLevel.values()) {
                assertEquals(ThresholdSetting.INHERIT, second.getThreshold(side, level));
            }
        }
        assertEquals("15", editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getText());
    }

    public void testReadOnlyProfile() {
        final ThresholdEditorPanel editor = new ThresholdEditorPanel(() -> changes++);
        editor.setMetricInstance(cyclomatic(), false);
        assertFalse(editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).isEnabled());
    }

    public void testRatioValuesArePercentages() {
        final MetricInstance instance = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        instance.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        final ThresholdEditorPanel editor = editor(instance);
        assertEquals("50", editor.valueField(Side.BELOW, ThresholdLevel.WARNING).getText());
        assertTrue(editor.isPercentShown());
    }

    public void testNonFiniteValuesAreIgnored() {
        final MetricInstance instance = cyclomatic();
        final ThresholdEditorPanel editor = editor(instance);
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);

        for (String text : new String[]{"NaN", "Infinity"}) {
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText(text);
            assertEquals(text, new ThresholdSetting.Custom(10),
                    instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        }
        assertNull(ThresholdInput.parse("-Infinity"));
    }

    private ThresholdEditorPanel customAboveWarning(MetricInstance instance) {
        final ThresholdEditorPanel editor = editor(instance);
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        return editor;
    }

    // G-04: the number is read and shown in the language of the plugin, and read strictly
    public void testTheValueIsReadWithTheNumberFormatOfThePluginLanguage() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final MetricInstance instance = cyclomatic();
            final ThresholdEditorPanel editor = customAboveWarning(instance);

            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12,5");
            assertNull(editor.validateThresholds());
            assertEquals(new ThresholdSetting.Custom(12.5), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));

            // MTR-44: a value pasted from the English side is read as well
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("3.5");
            assertNull(editor.validateThresholds());
            assertEquals(new ThresholdSetting.Custom(3.5), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));

            // "1.000" is how the table shows a thousand, not 1
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("1.000");
            assertNotNull(editor.validateThresholds());
            assertEquals(new ThresholdSetting.Custom(3.5), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));

            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12,5");
            editor.setMetricInstance(instance, true);
            assertEquals("12,5", editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getText());
            return null;
        });
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricInstance instance = cyclomatic();
            final ThresholdEditorPanel editor = customAboveWarning(instance);

            // MTR-44: the separator of the other language is understood too
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12,5");
            assertNull(editor.validateThresholds());
            assertEquals(new ThresholdSetting.Custom(12.5), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            // "1,000" is how English writes a thousand, not 1
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("1,000");
            assertNotNull(editor.validateThresholds());
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12.5");
            assertNull(editor.validateThresholds());
            editor.setMetricInstance(instance, true);
            assertEquals("12.5", editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getText());
            return null;
        });
    }

    public void testTrailingGarbageIsRejected() {
        final ThresholdEditorPanel editor = customAboveWarning(cyclomatic());
        for (String text : new String[]{"12f", "12 13", "1e", "0x10"}) {
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText(text);
            assertNotNull(text, editor.validateThresholds());
        }
    }

    public void testACountThresholdCannotBeNegative() {
        final MetricInstance instance = cyclomatic();
        final ThresholdEditorPanel editor = customAboveWarning(instance);

        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("-5");

        assertNotNull(editor.validateThresholds());
        assertEquals("error",
                editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getClientProperty("JComponent.outline"));
        assertEquals(new ThresholdSetting.Custom(10), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));

        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("0");
        assertNull(editor.validateThresholds());
    }

    // R2-2: some ratios go beyond 100 % (True comment ratio is comment lines per line of code)
    public void testARatioThresholdCannotBeNegative() {
        final MetricInstance instance = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        instance.setEnabled(true);
        final ThresholdEditorPanel editor = editor(instance);
        editor.modeBox(Side.BELOW, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            editor.valueField(Side.BELOW, ThresholdLevel.WARNING).setText("-10");
            final ValidationInfo info = editor.validateThresholds();
            assertNotNull(info);
            assertEquals("Enter a percentage of 0 or more", info.message);
            return null;
        });
        for (String text : new String[]{"0", "50", "100", "150"}) {
            editor.valueField(Side.BELOW, ThresholdLevel.WARNING).setText(text);
            assertNull(text, editor.validateThresholds());
            assertEquals(new ThresholdSetting.Custom(Double.parseDouble(text)),
                    instance.getThreshold(Side.BELOW, ThresholdLevel.WARNING));
        }
    }

    // Typed whole, or pasted from a table of the results in Spanish
    public void testARatioThresholdTakesTheNumberWithItsPercentSign() {
        final MetricInstance instance = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        instance.setEnabled(true);
        final ThresholdEditorPanel editor = editor(instance);
        editor.modeBox(Side.BELOW, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);

        for (String text : new String[]{"40", "41%", "42 %", "43\u00A0%"}) {
            editor.valueField(Side.BELOW, ThresholdLevel.WARNING).setText(text);
            assertNull(text, editor.validateThresholds());
            assertEquals(new ThresholdSetting.Custom(Double.parseDouble(text.substring(0, 2))),
                    instance.getThreshold(Side.BELOW, ThresholdLevel.WARNING));
        }
    }

    public void testInvalidTextIsOutlinedUntilItParses() {
        final ThresholdEditorPanel editor = editor(cyclomatic());
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        final JBTextField field = editor.valueField(Side.ABOVE, ThresholdLevel.WARNING);

        field.setText("abc");
        assertEquals("error", field.getClientProperty("JComponent.outline"));
        field.setText("12");
        assertNull(field.getClientProperty("JComponent.outline"));

        field.setText("");
        assertEquals("error", field.getClientProperty("JComponent.outline"));
        editor.setMetricInstance(cyclomatic(), true);
        assertNull(field.getClientProperty("JComponent.outline"));
    }

    public void testFractionsBecomePercentagesWithoutFloatNoise() {
        assertEquals(7.0, ThresholdInput.toPercent(0.07), 0.0);
        assertEquals(29.0, ThresholdInput.toPercent(0.29), 0.0);
        assertEquals("29", ThresholdInput.formatNumber(ThresholdInput.toPercent(0.29)));
    }

    public void testInvalidCustomValueIsReportedOnItsField() {
        final MetricInstance instance = cyclomatic();
        final ThresholdEditorPanel editor = editor(instance);
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);

        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12a");
        final ValidationInfo invalid = editor.validateThresholds();
        assertNotNull(invalid);
        assertSame(editor.valueField(Side.ABOVE, ThresholdLevel.WARNING), invalid.component);
        assertEquals(MetroBundle.message("threshold.editor.invalid.number"), invalid.message);

        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("");
        assertNotNull(editor.validateThresholds());

        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12.5");
        assertNull(editor.validateThresholds());
        assertEquals(new ThresholdSetting.Custom(12.5), instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    public void testThresholdsThatAreNotCustomAreNotValidated() {
        final ThresholdEditorPanel editor = editor(cyclomatic());
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12a");

        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.REFERENCE);

        assertNull(editor.validateThresholds());
    }

    public void testInvalidValueOfAnotherMetricStillBlocks() {
        final MetricInstance cyclomatic = cyclomatic();
        final ThresholdEditorPanel editor = editor(cyclomatic);
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12a");

        editor.setMetricInstance(new MetricInstance(MethodMetrics.COGNITIVE_COMPLEXITY), true);

        final ValidationInfo invalid = editor.validateThresholds();
        assertNotNull(invalid);
        assertTrue(invalid.message, invalid.message.contains(cyclomatic.getMetric().getAbbreviation()));
    }

    public void testInvalidValueOfADisabledMetricDoesNotBlock() {
        final MetricInstance cyclomatic = cyclomatic();
        final ThresholdEditorPanel editor = editor(cyclomatic);
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12a");
        final MetricInstance cognitive = new MetricInstance(MethodMetrics.COGNITIVE_COMPLEXITY);
        cognitive.setEnabled(true);
        editor.setMetricInstance(cognitive, true);

        cyclomatic.setEnabled(false);
        assertNull(editor.validateThresholds());

        // The text is kept: it blocks again when the metric is enabled again
        cyclomatic.setEnabled(true);
        assertNotNull(editor.validateThresholds());
    }

    public void testFixingTheValueClearsTheBlock() {
        final MetricInstance cyclomatic = cyclomatic();
        final ThresholdEditorPanel editor = editor(cyclomatic);
        editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12a");
        editor.setMetricInstance(new MetricInstance(MethodMetrics.COGNITIVE_COMPLEXITY), true);

        editor.setMetricInstance(cyclomatic, true);
        assertEquals("12a", editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).getText());
        editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12");

        assertNull(editor.validateThresholds());
    }

    public void testThresholdDialogBlocksIncoherentThresholds() {
        final ThresholdDialog dialog = new ThresholdDialog(getProject(), "p", List.of(cyclomatic()),
                new MetricsResult());
        try {
            final ThresholdEditorPanel editor = dialog.editor();
            editor.modeBox(Side.BELOW, ThresholdLevel.ERROR).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
            editor.valueField(Side.BELOW, ThresholdLevel.ERROR).setText("20");
            final ValidationInfo info = dialog.doValidate();
            assertNotNull(info);
            assertEquals(MetroBundle.message("threshold.editor.incoherent.overlap"), info.message);

            editor.valueField(Side.BELOW, ThresholdLevel.ERROR).setText("5");
            assertNull(dialog.doValidate());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    public void testThresholdDialogValidatesTheEditor() {
        final ThresholdDialog dialog = new ThresholdDialog(getProject(), "p", List.of(cyclomatic()),
                new MetricsResult());
        try {
            assertNull(dialog.doValidate());
            final ThresholdEditorPanel editor = dialog.editor();
            editor.modeBox(Side.ABOVE, ThresholdLevel.WARNING).setSelectedItem(ThresholdEditorPanel.Mode.CUSTOM);
            editor.valueField(Side.ABOVE, ThresholdLevel.WARNING).setText("12a");
            assertNotNull(dialog.doValidate());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }
}
