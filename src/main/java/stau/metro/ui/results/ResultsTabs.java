package stau.metro.ui.results;

import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JTabbedPane;
import javax.swing.JViewport;
import javax.swing.SwingConstants;
import javax.swing.plaf.UIResource;
import java.awt.Component;
import java.awt.Point;

/// The tabs of the results, in one row that scrolls when they do not fit, so that a narrow window does not take a row
/// from the table.
///
/// The look and feel of the IDE has then a button that lists the tabs that are hidden, and keeps it, as a box at the end
/// of the row, also when none is. Here it is there only when it has something to list. With another look and feel, which
/// has no such button, nothing changes.
final class ResultsTabs extends JTabbedPane {

    ResultsTabs() {
        super(SwingConstants.TOP, SCROLL_TAB_LAYOUT);
    }

    @Override
    public void doLayout() {
        super.doLayout();
        final Component button = find(JButton.class);
        final Component viewport = find(JViewport.class);
        if (button != null && viewport instanceof JViewport tabs && allFit(tabs)) {
            button.setBounds(0, 0, 0, 0);
            tabs.setSize(getWidth() - tabs.getX() - getInsets().right, tabs.getHeight());
            tabs.setViewPosition(new Point(0, tabs.getViewPosition().y));
        }
    }

    // By the row of the tabs, whose width the look and feel has just worked out: to ask for the bounds of a tab lays all
    // of this out again
    private boolean allFit(JViewport tabs) {
        final Component row = tabs.getView();
        return row != null && row.getPreferredSize().width <= getWidth() - getInsets().left - getInsets().right;
    }

    // The parts of the look and feel, not those of the results
    private <T extends Component> @Nullable Component find(Class<T> type) {
        for (final Component component : getComponents()) {
            if (type.isInstance(component) && component instanceof UIResource) {
                return component;
            }
        }
        return null;
    }
}
