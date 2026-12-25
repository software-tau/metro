package stau.metro.ui.help;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.JBUI;
import stau.metro.core.Metric;
import stau.metro.help.RowContext;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;

import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;

import static stau.metro.testutil.Languages.english;

public class HelpPaneTest extends BasePlatformTestCase {

    public void testTheExplanationPaneUsesThePlatformHtmlKit() {
        final ExplanationDialog dialog = new ExplanationDialog(getProject());
        try {
            final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            HelpPane.loadDescription(new MetricInstance(metric), null, dialog.descriptionPane());

            assertFalse(HTMLEditorKit.class == dialog.descriptionPane().getEditorKit().getClass());
            assertTrue(dialog.descriptionPane().getText().contains(metric.getDisplayName()));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // The help gives the thresholds of the instance, those in force in its profile, and the value of the row
    public void testTheHelpShowsTheThresholdsInForceAndTheRowItWasOpenedFrom() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(3));
        final JEditorPane pane = new JEditorPane();
        HelpPane.configure(pane);

        english(() -> HelpPane.loadDescription(instance, RowContext.of(instance, "A.a()", 4), pane));

        final String text = ShownExplanation.plainText(pane);
        assertTrue(text, text.contains("Warning > 3 (custom threshold)"));
        assertTrue(text, text.contains("A.a()\n4: beyond the warning threshold (> 3)"));
        assertEquals(0, pane.getCaretPosition());
    }

    // As the thresholds of a metric are edited under its help: the text follows them and the reader stays where he was
    public void testAHelpLoadedAgainStaysWhereTheReaderWas() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final JEditorPane pane = new JEditorPane();
        HelpPane.configureWithMargin(pane);
        final JScrollPane scroll = new JScrollPane(pane);
        scroll.setSize(300, 100);
        english(() -> HelpPane.loadDescription(instance, null, pane));
        layOut(scroll);
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertTrue(pane.getHeight() + " px", pane.getHeight() > 200);
        scroll.getViewport().setViewPosition(new Point(0, 80));

        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(3));
        english(() -> HelpPane.reloadDescription(instance, null, pane));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();

        assertTrue(ShownExplanation.plainText(pane).contains("Warning > 3 (custom threshold)"));
        assertEquals(new Point(0, 80), scroll.getViewport().getViewPosition());

        // and from its start when it is loaded as that of another metric
        english(() -> HelpPane.loadDescription(instance, null, pane));
        assertEquals(0, pane.getCaretPosition());
    }

    private static void layOut(Component component) {
        component.doLayout();
        if (component instanceof Container container) {
            for (final Component child : container.getComponents()) {
                layOut(child);
            }
        }
    }

    // The text does not start at the edge of a pane that fills its scroll pane; the description under the list of
    // profiles of Calculate Metrics, which is a line among others, has no margin
    public void testOnlyAPaneWithMarginHasOne() {
        final JEditorPane plain = new JEditorPane();
        HelpPane.configure(plain);
        final JEditorPane withMargin = new JEditorPane();
        HelpPane.configureWithMargin(withMargin);

        assertEquals(JBUI.insets(8, 12), withMargin.getInsets());
        assertFalse(JBUI.insets(8, 12).equals(plain.getInsets()));
        assertFalse(withMargin.isEditable());
        assertFalse(HTMLEditorKit.class == withMargin.getEditorKit().getClass());
    }
}
