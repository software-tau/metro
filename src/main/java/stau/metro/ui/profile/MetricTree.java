package stau.metro.ui.profile;

import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TreeSpeedSearch;
import com.intellij.ui.render.RenderingUtil;
import com.intellij.ui.speedSearch.SpeedSearchSupply;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.ThreeStateCheckBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.core.Metric;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.EmptyTexts;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The checkbox tree of the profile editor: one group per level or quality aspect, one leaf per metric of the
 * profile shown. Space, a double click on a leaf or a click on a checkbox enables or disables metrics, except in a
 * prebuilt profile.
 */
final class MetricTree extends Tree {

    interface ToggleListener {
        void metricToggled(@NotNull MetricInstance instance);

        void groupToggled();
    }

    private final Supplier<@Nullable MetricsProfile> profile;
    private final ToggleListener listener;

    MetricTree(Supplier<@Nullable MetricsProfile> profile, ToggleListener listener) {
        this.profile = profile;
        this.listener = listener;
        EmptyTexts.install(this);
        rebuild("", false, null);
        setCellRenderer(new ProfileTreeCellRenderer());
        setRootVisible(false);
        setShowsRootHandles(true);
        putClientProperty("JTree.lineStyle", "Angled");

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                // A space typed into the speed search is part of the search text
                if (e.getKeyCode() == KeyEvent.VK_SPACE && SpeedSearchSupply.getSupply(MetricTree.this) == null) {
                    toggleSelectedNodes();
                    e.consume();
                }
            }
        });
        new DoubleClickListener() {
            @Override
            protected boolean onDoubleClick(@NotNull MouseEvent event) {
                // The click handler has already acted on each click that landed on the checkbox
                if (isOnCheckbox(event.getPoint())) {
                    return false;
                }
                toggleLeafAt(event.getPoint());
                return true;
            }
        }.installOn(this);
        TreeSpeedSearch.installOn(this, false, treePath -> {
            final DefaultMutableTreeNode node = (DefaultMutableTreeNode) treePath.getLastPathComponent();
            final Object userObject = node.getUserObject();
            return userObject instanceof MetricInstance metricInstance
                    ? metricInstance.getMetric().getAbbreviation() + ' ' + metricInstance.getMetric().getDisplayName()
                    : userObject.toString();
        });
    }

    /**
     * Builds the tree again from the profile shown, with the metrics that match the filter.
     *
     * @param onlyEnabled whether it leaves out those that the profile has disabled now; one disabled later stays until
     *                    the tree is built again, to be enabled back
     * @param keepSelected the metric to select again if it is still in the tree: replacing the model
     *                     clears the selection, so the caller passes the one it had
     */
    void rebuild(String filter, boolean onlyEnabled, @Nullable MetricInstance keepSelected) {
        final MetricsProfile shown = profile.get();
        final MetricTreeNode root = MetricTreeBuilder.build(
                shown == null ? List.of() : shown.getMetricInstances().stream()
                        .filter(instance -> !onlyEnabled || instance.isEnabled()).toList(),
                StauMetroConfig.getInstance().isGroupMetricsByAspect(),
                MetricFilter.matching(filter));
        setModel(new DefaultTreeModel(root));
        enableGroupNodes();
        expandPath(new TreePath(root));
        expandGroups();
        selectLeaf(keepSelected);
    }

    private void selectLeaf(@Nullable MetricInstance instance) {
        if (instance == null) {
            return;
        }
        final Enumeration<TreeNode> nodes = root().depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            final MetricTreeNode node = (MetricTreeNode) nodes.nextElement();
            if (node.getUserObject() == instance) {
                final TreePath path = new TreePath(node.getPath());
                setSelectionPath(path);
                scrollPathToVisible(path);
                return;
            }
        }
    }

    /**
     * Selects the leaf of a metric and scrolls to it.
     *
     * @return false when the tree has no leaf for it, as when the filter hides it
     */
    boolean select(@NotNull Metric metric) {
        final Enumeration<TreeNode> nodes = root().depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            if (((MetricTreeNode) nodes.nextElement()).getUserObject() instanceof MetricInstance instance
                    && instance.getMetric().getId().equals(metric.getId())) {
                selectLeaf(instance);
                return true;
            }
        }
        return false;
    }

    /**
     * Puts the instances of the profile now shown in the leaves, which keep their place. A metric the profile does
     * not have (one saved by an older version, or a Kotlin metric with the Kotlin plugin off) is a metric disabled in
     * that profile: its leaf is unchecked and keeps the instance it had.
     */
    void rebindToProfile() {
        final MetricsProfile shown = profile.get();
        if (shown == null) {
            return;
        }
        for (MetricTreeNode group : groups()) {
            for (int j = 0; j < group.getChildCount(); j++) {
                final MetricTreeNode metricNode = (MetricTreeNode) group.getChildAt(j);
                final MetricInstance current = (MetricInstance) metricNode.getUserObject();
                final MetricInstance rebound = shown.getMetricInstance(current.getMetric());
                if (rebound == null) {
                    metricNode.enabled = false;
                } else {
                    metricNode.setUserObject(rebound);
                    metricNode.enabled = rebound.isEnabled();
                }
            }
        }
        enableGroupNodes();
        treeDidChange();
    }

    void expandGroups() {
        groupPaths().forEach(this::expandPath);
    }

    void collapseGroups() {
        groupPaths().forEach(this::collapsePath);
    }

    /** The double click: toggles the leaf under the mouse, whatever is selected; nothing for a group or no node. */
    void toggleLeafAt(Point point) {
        final TreePath path = getPathForLocation(point.x, point.y);
        if (path != null && path.getLastPathComponent() instanceof MetricTreeNode node && node.isLeaf()) {
            toggleNodes(node);
        }
    }

    void toggleSelectedNodes() {
        toggleNodes(getSelectedNodes(MetricTreeNode.class, null));
    }

    private void toggleNodes(MetricTreeNode... nodes) {
        if (!isProfileEditable()) {
            return;
        }
        final Set<MetricTreeNode> parents = new HashSet<>();
        for (MetricTreeNode node : nodes) {
            if (node.getChildCount() > 0) {
                parents.add(node);
            }
        }
        for (MetricTreeNode node : nodes) {
            final MetricTreeNode parent = (MetricTreeNode) node.getParent();
            if (parents.contains(parent)) {
                continue;
            }
            // A group checks all its metrics unless all are checked: partly checked, it goes to all, not to none
            node.enabled = node.getChildCount() > 0 ? stateOf(node) != ThreeStateCheckBox.State.SELECTED
                    : !node.enabled;
            if (node.getUserObject() instanceof MetricInstance instance) {
                instance.setEnabled(node.enabled);
                listener.metricToggled(instance);
            } else {
                final Enumeration<?> children = node.children();
                while (children.hasMoreElements()) {
                    final MetricTreeNode child = (MetricTreeNode) children.nextElement();
                    child.enabled = node.enabled;
                    // MetricTreeBuilder makes two levels: the children of a group are metrics
                    if (child.getUserObject() instanceof MetricInstance instance) {
                        instance.setEnabled(node.enabled);
                    }
                }
                listener.groupToggled();
            }
        }
        enableGroupNodes();
        repaint();
    }

    private void enableGroupNodes() {
        for (MetricTreeNode group : groups()) {
            group.enabled = stateOf(group) != ThreeStateCheckBox.State.NOT_SELECTED;
            ((DefaultTreeModel) getModel()).nodeChanged(group);   // its row takes the width of its new count
        }
    }

    // A group is checked when all its metrics are, partly when only some are
    private static ThreeStateCheckBox.State stateOf(MetricTreeNode node) {
        if (node.getChildCount() == 0) {
            return node.enabled ? ThreeStateCheckBox.State.SELECTED : ThreeStateCheckBox.State.NOT_SELECTED;
        }
        final int enabled = enabledIn(node);
        if (enabled == 0) {
            return ThreeStateCheckBox.State.NOT_SELECTED;
        }
        return enabled == node.getChildCount() ? ThreeStateCheckBox.State.SELECTED
                : ThreeStateCheckBox.State.DONT_CARE;
    }

    private static int enabledIn(MetricTreeNode group) {
        int enabled = 0;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (((MetricTreeNode) group.getChildAt(i)).enabled) {
                enabled++;
            }
        }
        return enabled;
    }

    private List<MetricTreeNode> groups() {
        return Collections.list(root().children()).stream().map(MetricTreeNode.class::cast).toList();
    }

    private List<TreePath> groupPaths() {
        final TreePath rootPath = new TreePath(root());
        return groups().stream().map(rootPath::pathByAddingChild).toList();
    }

    private MetricTreeNode root() {
        return (MetricTreeNode) getModel().getRoot();
    }

    private boolean isProfileEditable() {
        final MetricsProfile shown = profile.get();
        return shown != null && !shown.isPrebuilt();
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        final Dimension size = super.getPreferredScrollableViewportSize();
        return new Dimension(size.width + JBUI.scale(10), size.height);
    }

    @Override
    protected void processMouseEvent(MouseEvent e) {
        if (e.getID() == MouseEvent.MOUSE_CLICKED && isProfileEditable()) {
            final int row = getRowForLocation(e.getX(), e.getY());
            if (isOnCheckbox(e.getPoint())) {
                toggleNodes((MetricTreeNode) getPathForRow(row).getLastPathComponent());
                e.consume();
                setSelectionRow(row);
            }
        }

        if (!e.isConsumed()) {
            super.processMouseEvent(e);
        }
    }

    private boolean isOnCheckbox(Point point) {
        final int row = getRowForLocation(point.x, point.y);
        if (row < 0) {
            return false;
        }
        final Rectangle rowBounds = getRowBounds(row);
        final ProfileTreeCellRenderer renderer = (ProfileTreeCellRenderer) getCellRenderer();
        renderer.setBounds(rowBounds);
        final Rectangle checkBounds = renderer.checkBox.getBounds();
        checkBounds.setLocation(rowBounds.getLocation());
        return checkBounds.contains(point);
    }

    @TestOnly
    String renderedText(TreePath path) {
        final ProfileTreeCellRenderer renderer = render(path, false);
        return renderer.label.getCharSequence(false).toString();
    }

    // The colour of the second fragment of the label, the "level · " one.
    @TestOnly
    Color renderedLevelForeground(TreePath path, boolean selected) {
        final SimpleColoredComponent.ColoredIterator iterator = render(path, selected).label.iterator();
        iterator.next();
        iterator.next();
        return iterator.getTextAttributes().getFgColor();
    }

    @TestOnly
    Color renderedBackground(TreePath path, boolean selected) {
        return render(path, selected).getBackground();
    }

    private ProfileTreeCellRenderer render(TreePath path, boolean selected) {
        final ProfileTreeCellRenderer renderer = (ProfileTreeCellRenderer) getCellRenderer();
        renderer.getTreeCellRendererComponent(this, path.getLastPathComponent(), selected, false, true, 0, false);
        return renderer;
    }

    private class ProfileTreeCellRenderer extends JPanel implements TreeCellRenderer {

        private final SimpleColoredComponent label;
        private final ThreeStateCheckBox checkBox;

        @SuppressWarnings("OverridableMethodCallInConstructor")
        ProfileTreeCellRenderer() {
            super(new BorderLayout(JBUI.scale(4), JBUI.scale(4)));
            checkBox = new ThreeStateCheckBox();
            label = new SimpleColoredComponent();
            add(checkBox, BorderLayout.WEST);
            add(label, BorderLayout.CENTER);
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                      boolean leaf, int row, boolean hasFocus) {
            final MetricTreeNode node = (MetricTreeNode) value;
            final Object object = node.getUserObject();

            final ThreeStateCheckBox.State state = stateOf(node);
            checkBox.setState(state);

            final Color background = RenderingUtil.getBackground(tree, selected);
            final Color foreground = RenderingUtil.getForeground(tree, selected);
            checkBox.setBackground(background);
            setBackground(background);
            setForeground(foreground);
            checkBox.setForeground(foreground);
            label.setForeground(foreground);
            checkBox.setEnabled(isProfileEditable());

            // Grey is unreadable on the selection background.
            final SimpleTextAttributes secondary = selected
                    ? new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, foreground)
                    : SimpleTextAttributes.GRAYED_ATTRIBUTES;
            label.clear();
            label.setFont(tree.getFont());
            if (object instanceof MetricInstance instance) {
                // The abbreviation, by which the results name the metric, and the level, which tells apart those of one
                // name, go first: a long name is cut at its end
                label.append(instance.getMetric().getAbbreviation() + " · ", secondary);
                if (node.getParent() instanceof MetricTreeNode parent
                        && parent.getUserObject() instanceof MetricTreeGroup group && group.aspect() != null) {
                    label.append(LevelNames.shortName(instance.getMetric().getLevel()) + " · ", secondary);
                }
                label.append(instance.getMetric().getDisplayName(), SimpleTextAttributes.REGULAR_ATTRIBUTES);
            } else {
                label.append(object.toString(), SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
                // Of the metrics in view, as the checkbox: a filter leaves out the others
                label.append("  " + MetroBundle.message("profile.tree.group.count", enabledIn(node),
                        node.getChildCount()), secondary);
            }

            getAccessibleContext().setAccessibleName(MetroBundle.message(switch (state) {
                case SELECTED -> "profile.tree.row.checked";
                case NOT_SELECTED -> "profile.tree.row.unchecked";
                case DONT_CARE -> "profile.tree.row.partial";
            }, label.getCharSequence(false).toString()));
            return this;
        }
    }
}
