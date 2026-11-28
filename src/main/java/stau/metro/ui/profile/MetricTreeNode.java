package stau.metro.ui.profile;

import javax.swing.tree.DefaultMutableTreeNode;

/// A node of the metrics tree: a group ([MetricTreeGroup]) or a metric instance of the profile shown. `enabled` is
/// the state of its checkbox; a group is enabled when some of its metrics are.
final class MetricTreeNode extends DefaultMutableTreeNode {

    boolean enabled;

    MetricTreeNode(final Object userObject, final boolean enabled) {
        super(userObject);
        this.enabled = enabled;
    }
}
