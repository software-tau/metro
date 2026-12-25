package stau.metro.ui.profile;

import stau.metro.core.Metric;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.testutil.Profiles;
import stau.metro.ui.help.HelpPane;
import stau.metro.ui.help.PressedKey;
import stau.metro.ui.help.ShownExplanation;
import stau.metro.ui.thresholds.ThresholdEditorAccess;

import javax.accessibility.AccessibleHyperlink;
import javax.accessibility.AccessibleHypertext;
import javax.swing.JEditorPane;
import javax.swing.event.HyperlinkEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// What the description pane of the profiles dialog shows: the profile chosen, with its details, or the node selected
/// in the tree; the thresholds that a metric has in the profile shown, as they are edited; and where its links lead.
public class MetricsConfigurationHelpTest extends ConfigurationDialogTestCase {

    private static final Metric LINES = MethodMetrics.LINES_OF_CODE;

    private MetricsProfile designSmells() {
        return Profiles.prebuilt("design-smells");
    }

    // The heading of the help of a metric
    private static String titleOf(Metric metric) {
        return metric.getDisplayName() + " (" + metric.getAbbreviation() + ")";
    }

    // What a pane shows of a page, without its markup
    private static String textOf(String html) {
        final JEditorPane pane = new JEditorPane();
        HelpPane.configure(pane);
        HelpPane.show(html, pane);
        return ShownExplanation.plainText(pane);
    }

    // The tree gets the focus, as when the user goes back to it
    private void focusTheTree() {
        for (FocusListener listener : dialog.metricsTree().getFocusListeners()) {
            listener.focusGained(new FocusEvent(dialog.metricsTree(), FocusEvent.FOCUS_GAINED));
        }
    }

    private void follow(String target) {
        final JEditorPane pane = dialog.descriptionPane();
        pane.fireHyperlinkUpdate(new HyperlinkEvent(pane, HyperlinkEvent.EventType.ACTIVATED, null, target));
    }

    private String selectedMetricId() {
        final TreePath path = dialog.metricsTree().getSelectionPath();
        return path != null && ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject()
                instanceof MetricInstance instance ? instance.getMetric().getId() : null;
    }

    private void selectMode(ThresholdLevel level, String mode) {
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, level, mode);
    }

    public void testTheDialogOpensOnTheDescriptionOfItsProfile() {
        assertEquals(textOf(MetricHelpRenderer.profileHelp(quickHealthCheck)), describedText());
        assertEquals(quickHealthCheck.getName(), describedTitle());
        assertNotNull(MetricHelpBundle.find("profile." + PrebuiltMetricProfile.QUICK_HEALTH_CHECK + ".description"));
        assertEquals(0, dialog.descriptionPane().getCaretPosition());
    }

    // The rules of the design smells are too long for the line under the list of Calculate Metrics: they are here
    public void testAPrebuiltProfileChosenIsDescribedWithItsDetails() {
        english(() -> {
            selectMetric(CYCLOMATIC);

            dialog.profilesDropdown().setSelectedItem(designSmells());

            assertEquals(designSmells().getName(), describedTitle());
            assertTrue(describedText(), describedText().contains(
                    "God Class: class ATFD above 5, WMC 47 or more and TCC below 33%."));
            assertTrue(describedText(), describedText().contains("When to use: "));
            // the metric stays selected, with its thresholds in the editor
            assertEquals(CYCLOMATIC, selectedMetricId());
            assertEquals("REFERENCE",
                    ThresholdEditorAccess.mode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING));
        });
        spanish(() -> {
            dialog.profilesDropdown().setSelectedItem(quickHealthCheck);
            dialog.profilesDropdown().setSelectedItem(designSmells());

            assertTrue(describedText(), describedText().contains("Clase dios: ATFD de la clase mayor que 5"));
            assertTrue(describedText(), describedText().contains("Cuándo usarlo: "));
        });
    }

    // A profile of the user has no description: that of the node selected stays
    public void testAProfileOfTheUserChosenLeavesTheDescriptionOfTheNode() {
        selectMetric(CYCLOMATIC);

        dialog.profilesDropdown().setSelectedItem(copy);

        assertEquals(titleOf(MethodMetrics.CYCLOMATIC_COMPLEXITY), describedTitle());
    }

    public void testANodeSelectedTakesThePlaceOfTheDescriptionOfTheProfile() {
        selectMetric(CYCLOMATIC);

        assertEquals(titleOf(MethodMetrics.CYCLOMATIC_COMPLEXITY), describedTitle());
    }

    // The node may be the one selected already, which selects nothing: going back to the tree is enough
    public void testTheDescriptionOfTheNodeComesBackWithTheFocusOfTheTree() {
        selectMetric(CYCLOMATIC);
        dialog.profilesDropdown().setSelectedItem(designSmells());
        assertFalse(titleOf(MethodMetrics.CYCLOMATIC_COMPLEXITY).equals(describedTitle()));

        focusTheTree();

        assertEquals(titleOf(MethodMetrics.CYCLOMATIC_COMPLEXITY), describedTitle());
    }

    public void testTheHelpOfAMetricGivesTheThresholdsOfTheProfileShownAsTheyAreEdited() {
        english(() -> {
            dialog.profilesDropdown().setSelectedItem(copy);
            selectMetric(CYCLOMATIC);
            assertTrue(describedText(), describedText().contains("Higher is worse · Warning > 10 · Error > 20"));

            selectMode(ThresholdLevel.WARNING, "CUSTOM");
            ThresholdEditorAccess.valueField(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING)
                    .setText("15");
            assertEquals(titleOf(MethodMetrics.CYCLOMATIC_COMPLEXITY), describedTitle());
            assertTrue(describedText(),
                    describedText().contains("Higher is worse · Warning > 15 (custom threshold) · Error > 20"));

            selectMode(ThresholdLevel.WARNING, "OFF");
            assertTrue(describedText(), describedText().contains("Higher is worse · Error > 20"));

            selectMode(ThresholdLevel.ERROR, "OFF");
            assertTrue(describedText(), describedText().contains("Higher is worse · Thresholds off"));

            // the same metric in another profile has the thresholds of that one
            dialog.profilesDropdown().setSelectedItem(quickHealthCheck);
            focusTheTree();
            assertTrue(describedText(), describedText().contains("Higher is worse · Warning > 10 · Error > 20"));
        });
    }

    // The thresholds are edited under the description of the profile: the one of their metric takes its place
    public void testEditingTheThresholdsShowsTheHelpOfTheirMetric() {
        english(() -> {
            dialog.profilesDropdown().setSelectedItem(copy);
            selectMetric(CYCLOMATIC);
            dialog.profilesDropdown().setSelectedItem(quickHealthCheck);
            dialog.profilesDropdown().setSelectedItem(copy);
            dialog.descriptionPane().setText("");

            selectMode(ThresholdLevel.WARNING, "OFF");

            assertEquals(titleOf(MethodMetrics.CYCLOMATIC_COMPLEXITY), describedTitle());
            assertTrue(describedText(), describedText().contains("Higher is worse · Error > 20"));
        });
    }

    public void testALinkToAMetricSelectsItInTheTree() {
        selectMetric(CYCLOMATIC);

        follow("metric:" + LINES.getId());

        assertEquals(LINES.getId(), selectedMetricId());
        assertEquals(titleOf(LINES), describedTitle());
        assertTrue(dialog.metricsTree().isVisible(dialog.metricsTree().getSelectionPath()));
    }

    public void testALinkToAMetricThatTheFilterHidesClearsTheFilter() {
        selectMetric(CYCLOMATIC);
        dialog.filterTree("cyclomatic");
        assertEquals(CYCLOMATIC, selectedMetricId());

        follow("metric:" + LINES.getId());

        assertEquals("", dialog.filterText());
        assertEquals(LINES.getId(), selectedMetricId());
        assertEquals(titleOf(LINES), describedTitle());
    }

    // As a click does, from the link that Tab goes to and from the one of a screen reader
    public void testALinkIsFollowedWithoutAMouse() {
        final JEditorPane pane = dialog.descriptionPane();
        selectMetric(CYCLOMATIC);
        showALink(pane);

        assertTrue(PressedKey.in(pane, "TAB"));
        assertTrue(PressedKey.in(pane, "ENTER"));
        assertEquals(LINES.getId(), selectedMetricId());

        selectMetric(CYCLOMATIC);
        showALink(pane);
        final AccessibleHyperlink link =
                ((AccessibleHypertext) pane.getAccessibleContext().getAccessibleText()).getLink(0);
        assertEquals("Lines", link.getAccessibleActionDescription(0));
        assertTrue(link.doAccessibleAction(0));
        assertEquals(LINES.getId(), selectedMetricId());
    }

    private static void showALink(JEditorPane pane) {
        HelpPane.show("<html><body><p>See <a href=\"metric:" + LINES.getId() + "\">Lines</a>.</p></body></html>", pane);
    }

    // The filter stays when it shows the metric of the link
    public void testALinkToAMetricThatTheFilterShowsKeepsTheFilter() {
        dialog.filterTree("lines of code");

        follow("metric:" + LINES.getId());

        assertEquals("lines of code", dialog.filterText());
        assertEquals(LINES.getId(), selectedMetricId());
    }

    // From the description of the profile, also to the metric selected already
    public void testALinkOfTheDescriptionOfAProfileShowsTheMetric() {
        selectMetric(CYCLOMATIC);
        dialog.profilesDropdown().setSelectedItem(designSmells());

        follow("metric:" + CYCLOMATIC);

        assertEquals(CYCLOMATIC, selectedMetricId());
        assertEquals(titleOf(MethodMetrics.CYCLOMATIC_COMPLEXITY), describedTitle());
    }

    public void testALinkToAMetricThatIsNotRegisteredChangesNothing() {
        selectMetric(CYCLOMATIC);
        dialog.filterTree("cyclomatic");
        final String before = describedText();

        follow("metric:no.such.metric");

        assertEquals("cyclomatic", dialog.filterText());
        assertEquals(CYCLOMATIC, selectedMetricId());
        assertEquals(before, describedText());
    }
}
