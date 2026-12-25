package stau.metro.ui.profile;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TreeSpeedSearch;
import com.intellij.ui.speedSearch.SpeedSearchSupply;
import com.intellij.ui.render.RenderingUtil;
import com.intellij.util.ui.ThreeStateCheckBox;
import com.intellij.util.ui.UIUtil;
import stau.metro.catalog.AspectSelection;
import stau.metro.catalog.QualityAspect;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.thresholds.ThresholdEditorAccess;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

public class MetricTreeInteractionTest extends ConfigurationDialogTestCase {

    private MetricTreeGroup group(int index) {
        final DefaultMutableTreeNode root = (DefaultMutableTreeNode) dialog.metricsTree().getModel().getRoot();
        return (MetricTreeGroup) ((DefaultMutableTreeNode) root.getChildAt(index)).getUserObject();
    }

    private TreePath selectedPath() {
        return dialog.metricsTree().getSelectionPath();
    }

    public void testTheTreeIsGroupedByAspectByDefault() {
        assertEquals(AspectSelection.of(QualityAspect.SIZE), group(0).aspect());
    }

    public void testTheToggleGroupsByLevelKeepsTheSelectedMetricAndIsRemembered() {
        selectMetric(CYCLOMATIC);
        final ToggleAction action = dialog.groupByAspectAction();

        action.setSelected(TestActionEvent.createTestEvent(action), false);

        assertFalse(StauMetroConfig.getInstance().isGroupMetricsByAspect());
        assertNull(group(0).aspect());
        final Object selected = ((DefaultMutableTreeNode) selectedPath().getLastPathComponent()).getUserObject();
        assertEquals(CYCLOMATIC, ((MetricInstance) selected).getMetric().getId());
    }

    // G-09: the description pane is configured after the tree selected its first row, which left the page empty. A
    // dialog that opens on a prebuilt profile shows the description of that profile (MetricsConfigurationHelpTest):
    // the one of the node selected on opening is seen with a profile of the user, which has none of its own. Nothing
    // happens here between opening the dialog and reading its pane
    public void testTheDescriptionOfTheNodeSelectedOnOpeningIsShown() {
        Disposer.dispose(dialog.getDisposable());
        repository.setSelectedProfile(copy);
        dialog = new MetricsConfigurationDialog(getProject(), repository);

        final MetricsProfile shown = (MetricsProfile) dialog.profilesDropdown().getSelectedItem();
        assertEquals(copy.getName(), shown.getName());
        assertFalse(shown.isPrebuilt());
        assertEquals(AspectSelection.of(QualityAspect.SIZE), group(0).aspect());
        assertEquals(0, dialog.metricsTree().getSelectionRows()[0]);
        assertEquals(group(0).label(), describedTitle());
        assertTrue(dialog.descriptionPane().getText().contains(QualityAspect.SIZE.displayName()));
    }

    // A profile of the user has no description: the one of the group selected takes the place of that of the
    // prebuilt profile the dialog opened on
    public void testAProfileOfTheUserChosenShowsTheDescriptionOfTheGroupSelected() {
        assertEquals(0, dialog.metricsTree().getSelectionRows()[0]);
        assertEquals(quickHealthCheck.getName(), describedTitle());

        dialog.profilesDropdown().setSelectedItem(copy);

        assertEquals(group(0).label(), describedTitle());
        assertTrue(dialog.descriptionPane().getText().contains(QualityAspect.SIZE.displayName()));
    }

    public void testAnAspectNodeShowsItsDescription() {
        final DefaultMutableTreeNode root = (DefaultMutableTreeNode) dialog.metricsTree().getModel().getRoot();
        for (int i = 0; i < root.getChildCount(); i++) {
            final DefaultMutableTreeNode node = (DefaultMutableTreeNode) root.getChildAt(i);
            final MetricTreeGroup nodeGroup = (MetricTreeGroup) node.getUserObject();
            if (AspectSelection.of(QualityAspect.COMPLEXITY).equals(nodeGroup.aspect())) {
                dialog.metricsTree().setSelectionPath(new TreePath(node.getPath()));
            }
        }

        assertTrue(dialog.descriptionPane().getText().contains(QualityAspect.COMPLEXITY.displayName()));
    }

    // M6: toggling a group node (aspect or level) must mark the profile dirty too, like toggling a
    // leaf already does, so OK/Apply save it.
    public void testTogglingAGroupNodeMarksTheProfileDirty() {
        dialog.profilesDropdown().setSelectedItem(copy);
        dialog.metricsTree().setSelectionRow(0);
        assertFalse(dialog.isApplyEnabled());

        dialog.metricsTree().toggleSelectedNodes();

        assertTrue(dialog.isApplyEnabled());
    }

    private MetricInstance selectedInstance() {
        return (MetricInstance) ((DefaultMutableTreeNode) selectedPath().getLastPathComponent()).getUserObject();
    }

    // A click where the renderer lays out its checkbox, at the row of the path
    private void clickTheCheckboxOf(TreePath path) {
        final JTree tree = dialog.metricsTree();
        final int row = tree.getRowForPath(path);
        final Rectangle bounds = tree.getRowBounds(row);
        final Component renderer = tree.getCellRenderer().getTreeCellRendererComponent(
                tree, path.getLastPathComponent(), false, false, true, row, false);
        renderer.setBounds(bounds);
        renderer.doLayout();
        final JCheckBox checkbox = UIUtil.findComponentOfType((JComponent) renderer, JCheckBox.class);
        assertNotNull(checkbox);
        final int x = bounds.x + checkbox.getWidth() / 2;
        final int y = bounds.y + checkbox.getHeight() / 2;
        tree.dispatchEvent(new MouseEvent(tree, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, x, y, 1,
                false, MouseEvent.BUTTON1));
    }

    // The events Swing sends for one click of the given count: pressed, released, clicked. Both clicks of a double
    // click carry the same time stamp, so the multi-click interval of the platform cannot split them.
    // The double click listener compares screen positions and only accepts a release inside the component, so the
    // tree gets its size and the row is scrolled into view before the point of the clicks is measured: the size
    // depends on the fonts of the platform, and a point measured before it can fall outside the tree.
    private void layOutForClicksAt(JTree tree, TreePath path) {
        tree.setSize(tree.getPreferredSize());
        tree.scrollPathToVisible(path);
    }

    private void sendClick(JTree tree, long when, int x, int y, int clickCount) {
        for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED}) {
            tree.dispatchEvent(new MouseEvent(tree, id, when, MouseEvent.BUTTON1_DOWN_MASK, x, y, clickCount,
                    false, MouseEvent.BUTTON1));
        }
    }

    public void testADoubleClickOnTheCheckboxLeavesTheMetricAsItWas() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final TreePath path = selectedPath();
        final MetricTreeNode node = (MetricTreeNode) path.getLastPathComponent();
        final boolean before = node.enabled;
        final JTree tree = dialog.metricsTree();
        layOutForClicksAt(tree, path);
        final Rectangle bounds = tree.getRowBounds(tree.getRowForPath(path));
        final Component renderer = tree.getCellRenderer().getTreeCellRendererComponent(
                tree, node, false, false, true, tree.getRowForPath(path), false);
        renderer.setBounds(bounds);
        renderer.doLayout();
        final JCheckBox checkbox = UIUtil.findComponentOfType((JComponent) renderer, JCheckBox.class);
        assertNotNull(checkbox);
        final int x = bounds.x + checkbox.getWidth() / 2;
        final int y = bounds.y + checkbox.getHeight() / 2;

        final long when = System.currentTimeMillis();
        sendClick(tree, when, x, y, 1);
        sendClick(tree, when, x, y, 2);

        assertEquals(before, node.enabled);
    }

    public void testADoubleClickOutsideTheCheckboxTogglesTheMetricOnce() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final TreePath path = selectedPath();
        final MetricTreeNode node = (MetricTreeNode) path.getLastPathComponent();
        final boolean before = node.enabled;
        final JTree tree = dialog.metricsTree();
        layOutForClicksAt(tree, path);
        final Rectangle bounds = tree.getRowBounds(tree.getRowForPath(path));
        final int x = bounds.x + bounds.width - 5;
        final int y = bounds.y + bounds.height / 2;

        final long when = System.currentTimeMillis();
        sendClick(tree, when, x, y, 1);
        sendClick(tree, when, x, y, 2);

        assertEquals(!before, node.enabled);
    }

    public void testAClickOnTheCheckboxTogglesTheMetric() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final TreePath path = selectedPath();
        final MetricInstance instance = selectedInstance();
        assertTrue(instance.isEnabled());
        dialog.metricsTree().clearSelection();

        clickTheCheckboxOf(path);

        assertFalse(instance.isEnabled());
        assertFalse(((MetricTreeNode) path.getLastPathComponent()).enabled);
        assertEquals(path, selectedPath());
        assertTrue(dialog.isApplyEnabled());

        clickTheCheckboxOf(path);

        assertTrue(instance.isEnabled());
    }

    // What the double click listener of the tree runs at the point of the click
    private void doubleClickAt(Point point) {
        dialog.metricsTree().toggleLeafAt(point);
    }

    private Point centreOf(TreePath path) {
        final Rectangle bounds = dialog.metricsTree().getRowBounds(dialog.metricsTree().getRowForPath(path));
        return new Point(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
    }

    private MetricTreeNode leafOtherThan(MetricTreeNode leaf) {
        final DefaultMutableTreeNode root = (DefaultMutableTreeNode) dialog.metricsTree().getModel().getRoot();
        final Enumeration<?> nodes = root.depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            final MetricTreeNode node = (MetricTreeNode) nodes.nextElement();
            if (node != leaf && node.isLeaf() && node.getUserObject() instanceof MetricInstance) {
                return node;
            }
        }
        throw new AssertionError("no other leaf");
    }

    // G-01: the double click acts on the node under the mouse, not on the selected one
    public void testADoubleClickTogglesTheLeafUnderTheMouseNotTheSelectedOne() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final MetricTreeNode selected = (MetricTreeNode) selectedPath().getLastPathComponent();
        final MetricTreeNode other = leafOtherThan(selected);
        final boolean selectedBefore = selected.enabled;
        final boolean otherBefore = other.enabled;

        doubleClickAt(centreOf(new TreePath(other.getPath())));

        assertEquals(selectedBefore, selected.enabled);
        assertEquals(!otherBefore, other.enabled);
    }

    public void testADoubleClickOnAGroupOrOnNothingDoesNothing() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final MetricTreeNode root = (MetricTreeNode) dialog.metricsTree().getModel().getRoot();
        final MetricTreeNode group = (MetricTreeNode) root.getChildAt(0);
        final boolean[] before = enabledStates();

        doubleClickAt(new Point(5, dialog.metricsTree().getHeight() + 50));
        assertTrue(Arrays.equals(before, enabledStates()));
        doubleClickAt(centreOf(new TreePath(group.getPath())));
        assertTrue(Arrays.equals(before, enabledStates()));
        assertFalse(dialog.isApplyEnabled());
    }

    private boolean[] enabledStates() {
        final List<Boolean> states = new ArrayList<>();
        final DefaultMutableTreeNode root = (DefaultMutableTreeNode) dialog.metricsTree().getModel().getRoot();
        final Enumeration<?> nodes = root.depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            states.add(((MetricTreeNode) nodes.nextElement()).enabled);
        }
        final boolean[] result = new boolean[states.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = states.get(i);
        }
        return result;
    }

    private void pressSpaceInTheTree() {
        final JTree tree = dialog.metricsTree();
        // The key events of a tree that is not showing are not routed to it: call its listeners
        final KeyEvent event = new KeyEvent(tree, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
                KeyEvent.VK_SPACE, ' ');
        for (KeyListener listener : tree.getKeyListeners()) {
            listener.keyPressed(event);
        }
    }

    public void testSpaceTogglesTheSelectedLeaf() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);

        pressSpaceInTheTree();

        assertFalse(selectedInstance().isEnabled());
    }

    // G-02: a space typed into the speed search is part of the search text
    public void testSpaceDoesNotToggleWhileTheSpeedSearchIsActive() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        // The popup of a speed search exists only in a showing tree: install one that reports it active
        new TreeSpeedSearch(dialog.metricsTree(), false, null, path -> "") {
            @Override
            public boolean isPopupActive() {
                return true;
            }
        }.setupListeners();
        assertNotNull(SpeedSearchSupply.getSupply(dialog.metricsTree()));

        pressSpaceInTheTree();

        assertTrue(selectedInstance().isEnabled());
    }

    // G-03: a screen reader announces the metric and whether its checkbox is checked
    public void testTheRowsOfTheTreeHaveAnAccessibleNameWithTheTextAndTheState() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final TreePath path = selectedPath();
        final MetricInstance instance = selectedInstance();
        final String name = dialog.metricsTree().renderedText(path);
        assertTrue(name.contains(instance.getMetric().getDisplayName()));

        assertEquals(MetroBundle.message("profile.tree.row.checked", name), accessibleNameOf(path));

        dialog.metricsTree().toggleSelectedNodes();

        assertEquals(MetroBundle.message("profile.tree.row.unchecked", name), accessibleNameOf(path));
    }

    private String accessibleNameOf(TreePath path) {
        final JTree tree = dialog.metricsTree();
        final Component renderer = tree.getCellRenderer().getTreeCellRendererComponent(
                tree, path.getLastPathComponent(), false, false, true, tree.getRowForPath(path), false);
        return ((JComponent) renderer).getAccessibleContext().getAccessibleName();
    }

    // G-13: the checkbox of a group shows none, some or all of its metrics
    public void testTheCheckboxOfAGroupHasThreeStates() {
        dialog.profilesDropdown().setSelectedItem(copy);
        final MetricTreeNode root = (MetricTreeNode) dialog.metricsTree().getModel().getRoot();
        final MetricTreeNode group = (MetricTreeNode) root.getChildAt(0);
        assertTrue(group.getChildCount() >= 2);
        final TreePath groupPath = new TreePath(group.getPath());

        setLeaves(group, true, true);
        assertEquals(ThreeStateCheckBox.State.SELECTED, groupCheckboxState(groupPath));
        assertEquals(MetroBundle.message("profile.tree.row.checked", dialog.metricsTree().renderedText(groupPath)),
                accessibleNameOf(groupPath));

        setLeaves(group, true, false);
        assertEquals(ThreeStateCheckBox.State.DONT_CARE, groupCheckboxState(groupPath));
        assertEquals(MetroBundle.message("profile.tree.row.partial", dialog.metricsTree().renderedText(groupPath)),
                accessibleNameOf(groupPath));

        setLeaves(group, false, false);
        assertEquals(ThreeStateCheckBox.State.NOT_SELECTED, groupCheckboxState(groupPath));
    }

    // To see that a profile measures only complexity, without opening each group
    public void testAGroupSaysHowManyOfItsMetricsAreChecked() {
        dialog.profilesDropdown().setSelectedItem(copy);
        final MetricTreeNode group = (MetricTreeNode)
                ((MetricTreeNode) dialog.metricsTree().getModel().getRoot()).getChildAt(0);
        final TreePath path = new TreePath(group.getPath());
        final int metrics = group.getChildCount();

        setLeaves(group, true, false);
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final String text = dialog.metricsTree().renderedText(path);
            assertTrue(text, text.endsWith("  1 of " + metrics));
            return null;
        });
        setLeaves(group, true, true);
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final String text = dialog.metricsTree().renderedText(path);
            assertTrue(text, text.endsWith("  " + metrics + " de " + metrics));
            return null;
        });
    }

    // The metrics the filter leaves out are not counted, as they do not count for the checkbox either
    public void testTheCountOfAGroupIsOfTheMetricsInView() {
        dialog.filterTree("cyclomatic");
        final MetricTreeNode root = (MetricTreeNode) dialog.metricsTree().getModel().getRoot();
        assertTrue(root.getChildCount() > 0);
        for (int i = 0; i < root.getChildCount(); i++) {
            final MetricTreeNode group = (MetricTreeNode) root.getChildAt(i);
            final String text = dialog.metricsTree().renderedText(new TreePath(group.getPath()));
            assertTrue(text, text.endsWith(" " + group.getChildCount()));
        }
    }

    // R2-14: toggling a group goes from some of its metrics to all of them, and from all to none
    public void testTogglingAPartlyCheckedGroupChecksAllItsMetrics() {
        dialog.profilesDropdown().setSelectedItem(copy);
        final MetricTreeNode root = (MetricTreeNode) dialog.metricsTree().getModel().getRoot();
        final MetricTreeNode group = (MetricTreeNode) root.getChildAt(0);
        final TreePath groupPath = new TreePath(group.getPath());
        setLeaves(group, true, false);
        assertEquals(ThreeStateCheckBox.State.DONT_CARE, groupCheckboxState(groupPath));

        dialog.metricsTree().setSelectionPath(groupPath);
        dialog.metricsTree().toggleSelectedNodes();
        assertEquals(ThreeStateCheckBox.State.SELECTED, groupCheckboxState(groupPath));
        for (int i = 0; i < group.getChildCount(); i++) {
            assertTrue(((MetricInstance) ((MetricTreeNode) group.getChildAt(i)).getUserObject()).isEnabled());
        }

        dialog.metricsTree().toggleSelectedNodes();
        assertEquals(ThreeStateCheckBox.State.NOT_SELECTED, groupCheckboxState(groupPath));
        for (int i = 0; i < group.getChildCount(); i++) {
            assertFalse(((MetricInstance) ((MetricTreeNode) group.getChildAt(i)).getUserObject()).isEnabled());
        }
    }

    // The first leaf takes the first state, the others the second
    private void setLeaves(MetricTreeNode group, boolean first, boolean others) {
        for (int i = 0; i < group.getChildCount(); i++) {
            final MetricTreeNode leaf = (MetricTreeNode) group.getChildAt(i);
            if (leaf.enabled != (i == 0 ? first : others)) {
                dialog.metricsTree().setSelectionPath(new TreePath(leaf.getPath()));
                dialog.metricsTree().toggleSelectedNodes();
            }
        }
    }

    private ThreeStateCheckBox.State groupCheckboxState(TreePath path) {
        final JTree tree = dialog.metricsTree();
        final Component renderer = tree.getCellRenderer().getTreeCellRendererComponent(
                tree, path.getLastPathComponent(), false, true, false, tree.getRowForPath(path), false);
        return UIUtil.findComponentOfType((JComponent) renderer, ThreeStateCheckBox.class).getState();
    }

    public void testAPrebuiltProfileIgnoresTheToggle() {
        selectMetric(CYCLOMATIC);
        final TreePath path = selectedPath();
        final MetricInstance instance = selectedInstance();
        assertTrue(instance.isEnabled());

        clickTheCheckboxOf(path);
        dialog.metricsTree().toggleSelectedNodes();

        assertTrue(instance.isEnabled());
        assertTrue(((MetricTreeNode) path.getLastPathComponent()).enabled);
        assertFalse(dialog.isApplyEnabled());
    }

    public void testTogglingTheSelectedLeafSwitchesTheThresholdEditor() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final JComboBox<?> mode =
                ThresholdEditorAccess.modeBox(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING);
        assertTrue(mode.isEnabled());

        dialog.metricsTree().toggleSelectedNodes();

        assertFalse(mode.isEnabled());
        assertFalse(selectedInstance().isEnabled());

        dialog.metricsTree().toggleSelectedNodes();

        assertTrue(mode.isEnabled());
    }

    private AnAction treeToolbarAction(Icon icon) {
        Component top = dialog.metricsTree();
        while (top.getParent() != null) {
            top = top.getParent();
        }
        final ActionToolbar toolbar = UIUtil.uiTraverser(top).filter(ActionToolbar.class).first();
        assertNotNull(toolbar);
        return Arrays.stream(((DefaultActionGroup) toolbar.getActionGroup()).getChildActionsOrStubs())
                .filter(action -> action.getTemplatePresentation().getIcon() == icon)
                .findFirst().orElseThrow();
    }

    private List<Boolean> groupsExpanded() {
        final JTree tree = dialog.metricsTree();
        final DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        final List<Boolean> expanded = new ArrayList<>();
        for (int i = 0; i < root.getChildCount(); i++) {
            expanded.add(tree.isExpanded(new TreePath(((DefaultMutableTreeNode) root.getChildAt(i)).getPath())));
        }
        return expanded;
    }

    public void testCollapseAndExpandAllActOnEveryGroup() {
        final AnAction collapse = treeToolbarAction(AllIcons.Actions.Collapseall);
        final AnAction expand = treeToolbarAction(AllIcons.Actions.Expandall);
        assertTrue(groupsExpanded().size() > 1);
        assertFalse(groupsExpanded().contains(false));

        collapse.actionPerformed(TestActionEvent.createTestEvent(collapse));

        assertFalse(groupsExpanded().contains(true));

        expand.actionPerformed(TestActionEvent.createTestEvent(expand));

        assertFalse(groupsExpanded().contains(false));
    }

    // First the abbreviation, by which the results name the metric, and the level: the end of a long name is cut
    public void testALeafStartsWithItsAbbreviationAndItsLevelWhenGroupedByAspect() {
        selectMetric(CYCLOMATIC);
        final MetricInstance instance =
                (MetricInstance) ((DefaultMutableTreeNode) selectedPath().getLastPathComponent()).getUserObject();

        assertEquals("v(G) · " + LevelNames.shortName(MetricLevel.METHOD) + " · "
                        + instance.getMetric().getDisplayName(),
                dialog.metricsTree().renderedText(selectedPath()));
    }

    public void testTheLevelOfASelectedMetricUsesTheSelectionForeground() {
        selectMetric(CYCLOMATIC);

        assertEquals(RenderingUtil.getForeground(dialog.metricsTree(), true),
                dialog.metricsTree().renderedLevelForeground(selectedPath(), true));
    }

    public void testTheLevelOfAnUnselectedMetricStaysGrey() {
        selectMetric(CYCLOMATIC);

        assertEquals(SimpleTextAttributes.GRAYED_ATTRIBUTES.getFgColor(),
                dialog.metricsTree().renderedLevelForeground(selectedPath(), false));
    }

    public void testSelectedMetricUsesTheSelectionColourOfTheTree() {
        selectMetric(CYCLOMATIC);
        assertEquals(RenderingUtil.getBackground(dialog.metricsTree(), true),
                dialog.metricsTree().renderedBackground(selectedPath(), true));
    }
}
