package stau.metro.ui.results;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.wm.IdeFocusManager;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.LiteralText;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;

/// What can be done with the selected hot spot, at the end of the line of the filters of the Summary: nothing else says
/// that a row has a menu. The items of the menu that are used most are links there, as many as fit, and the last link
/// opens the whole menu. With no row selected it says how to open the code and the menu, when there is room for it.
///
/// It asks for the width of its last link, whatever the selection is, and takes what the line has left, if that link
/// fits: neither the selection nor these links change the height of what is above the rows.
final class SelectionLinks extends JPanel {

    private static final int GAP = 12;
    // Before the edge of the window
    private static final int MARGIN = 8;

    /// A link that runs an item of the menu of the row, or opens it when it has items of its own.
    private final class ItemLink extends ActionLink {

        private @Nullable AnAction action = null;

        ItemLink() {
            super("", (ActionListener) null);
            NoticeStrip.alsoWithEnter(this);
            addActionListener(event -> run());
        }

        private void run() {
            if (action instanceof ActionGroup group) {
                JBPopupFactory.getInstance().createActionGroupPopup(null, group,
                        DataManager.getInstance().getDataContext(table), JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
                        true).showUnderneathOf(this);
            } else if (action != null) {
                ActionManager.getInstance().tryToExecute(action, null, table, ActionPlaces.TOOLWINDOW_CONTENT, true);
            }
        }
    }

    private final HotSpotTable table;
    private final JBLabel hint = new JBLabel();
    private final ActionLink menu = new ActionLink("", (ActionListener) event -> openMenu());
    private final List<ItemLink> items = new ArrayList<>();
    // How many of the items there are for the selected row
    private int offered = 0;
    private boolean refreshAsked = false;

    SelectionLinks(@NotNull HotSpotTable table) {
        super(null);
        this.table = table;
        hint.setForeground(UIUtil.getContextHelpForeground());
        menu.setDropDownLinkIcon();
        NoticeStrip.alsoWithEnter(menu);
        add(hint);
        for (int i = 0; i < HotSpotTable.MAX_LINKS; i++) {
            final ItemLink link = new ItemLink();
            items.add(link);
            add(link);
        }
        add(menu);
        // Once for all the changes of a refresh of the rows, in which the selection goes and comes back
        table.getSelectionModel().addListSelectionListener(event -> refreshLater());
        refresh();
    }

    private void refreshLater() {
        if (!refreshAsked) {
            refreshAsked = true;
            SwingUtilities.invokeLater(() -> {
                refreshAsked = false;
                refresh();
            });
        }
    }

    /// Follows the selected row, in the language of the plugin.
    void refresh() {
        menu.setText(MetroBundle.message("summary.selection.menu"));
        LiteralText.setToolTip(menu, MetroBundle.message("summary.selection.menu.hint"));
        final int row = selectedRow();
        final List<HotSpotTable.RowLink> links = row < 0 ? List.of() : table.linksOf(row);
        offered = links.size();
        for (int i = 0; i < offered; i++) {
            items.get(i).setText(links.get(i).text());
            items.get(i).action = links.get(i).action();
        }
        final Component focused = focusedLink();
        fit();
        if (focused != null && !focused.isVisible()) {
            IdeFocusManager.getGlobalInstance().requestFocus(table, true);
        }
        revalidate();
        repaint();
    }

    private int selectedRow() {
        final int row = table.getSelectedRow();
        return row < table.getRowCount() ? row : -1;
    }

    private @Nullable Component focusedLink() {
        return List.of(getComponents()).stream().filter(Component::isFocusOwner).findFirst().orElse(null);
    }

    // The first links that fit beside the one of the menu, or the hint
    private void fit() {
        final boolean selected = selectedRow() >= 0;
        int left = room() - menu.getPreferredSize().width;
        boolean fits = selected;
        for (int i = 0; i < items.size(); i++) {
            final ItemLink link = items.get(i);
            left -= JBUI.scale(GAP) + link.getPreferredSize().width;
            fits = fits && i < offered && left >= 0;
            link.setVisible(fits);
        }
        menu.setVisible(selected && menu.getPreferredSize().width <= room());
        fitHint(selected);
    }

    // How to open the code and the menu or, without room for both, the menu, as a double click is what one tries first
    private void fitHint(boolean selected) {
        hint.setText(MetroBundle.message("summary.selection.hint"));
        if (hint.getPreferredSize().width > room()) {
            hint.setText(MetroBundle.message("summary.selection.hint.short"));
        }
        hint.setVisible(!selected && hint.getPreferredSize().width <= room());
    }

    private int room() {
        return getWidth() - JBUI.scale(MARGIN);
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(menu.getPreferredSize().width + JBUI.scale(MARGIN),
                Math.max(menu.getPreferredSize().height, hint.getPreferredSize().height));
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        final boolean otherWidth = width != getWidth();
        super.setBounds(x, y, width, height);
        if (otherWidth) {
            fit();
        }
    }

    // Against the right edge, the menu last
    @Override
    public void doLayout() {
        int right = room();
        for (int i = getComponentCount() - 1; i >= 0; i--) {
            final Component component = getComponent(i);
            if (component.isVisible()) {
                final Dimension size = component.getPreferredSize();
                right -= size.width;
                component.setBounds(right, (getHeight() - size.height) / 2, size.width, size.height);
                right -= JBUI.scale(GAP);
            }
        }
    }

    private void openMenu() {
        final int row = selectedRow();
        if (row >= 0) {
            final Point under = SwingUtilities.convertPoint(menu, 0, menu.getHeight(), table);
            ColumnMenu.show(table.menu(row, table.getCellRect(row, 0, true).getLocation()), table, under.x, under.y);
        }
    }

    @NotNull JBLabel hint() {
        return hint;
    }

    @NotNull ActionLink menuLink() {
        return menu;
    }

    /// The links of the items that are in sight.
    @NotNull List<ActionLink> itemLinks() {
        return items.stream().filter(Component::isVisible).map(ActionLink.class::cast).toList();
    }
}
