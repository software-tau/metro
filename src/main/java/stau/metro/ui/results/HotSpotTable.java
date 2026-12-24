package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.pom.Navigatable;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.TableSpeedSearch;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.export.MarkdownTable;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.frequency.FrequencyTexts;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Severity;
import stau.metro.ui.LiteralText;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static stau.metro.ui.results.HotSpotTableModel.CHANGE_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.COMMITS_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.COUNT_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.ELEMENT_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.EXCESS_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.EXPLANATION_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.LEVEL_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.PRIORITY_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.SEVERITY_COLUMN;
import static stau.metro.ui.results.HotSpotTableModel.SMELLS_COLUMN;

/**
 * The hot spots of the Summary, worst first, with the methods of a class folded under it: opens them, shows them in
 * their table, expands and collapses the classes, keeps the sort. A press on the arrow of a class, Right and Left, and
 * the menu expand and collapse; none of them opens the editor.
 */
final class HotSpotTable extends NavigatableTable {

    private static final int BALLOON_FADEOUT_MS = 3000;
    private static final int EXPLANATION_WIDTH = 420;
    private static final int SMELLS_WIDTH = 150;
    // The columns from left to right by default, those that the results have
    private static final int[] COLUMNS_IN_ORDER = {SEVERITY_COLUMN, ELEMENT_COLUMN, LEVEL_COLUMN, SMELLS_COLUMN,
            EXCESS_COLUMN, COMMITS_COLUMN, PRIORITY_COLUMN, COUNT_COLUMN, EXPLANATION_COLUMN, CHANGE_COLUMN};

    private final BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate;
    private final BiPredicate<MetricLevel, String> showInTable;
    private final @Nullable AcceptanceActions acceptances;
    // The line that Copy as Markdown puts above the rows: the global line of the Summary
    private Supplier<@Nullable String> markdownHeading = () -> null;
    // The last press was on an arrow and the button is still down
    private boolean arrowPressed = false;
    // The position among the hot spots of the row selected last, by the user or by Next Hot Spot and Previous Hot Spot,
    // kept once it leaves the rows; -1 for none
    private int lastHotSpot = -1;

    /** The position of a hot spot among those Next Hot Spot and Previous Hot Spot go through, counted from 0 */
    record HotSpotPosition(int index, int count) {
    }

    /** @param locate finds, in the EDT, what opens the element of a level from any thread; null when it has none */
    HotSpotTable(@NotNull BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate,
                 @NotNull BiPredicate<MetricLevel, String> showInTable) {
        this(locate, showInTable, null);
    }

    /** @param acceptances Accept... and Remove Acceptance of the menu of a hot spot; null for none */
    HotSpotTable(@NotNull BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate,
                 @NotNull BiPredicate<MetricLevel, String> showInTable, @Nullable AcceptanceActions acceptances) {
        this.locate = locate;
        this.showInTable = showInTable;
        this.acceptances = acceptances;
        setShowGrid(false);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        getSelectionModel().addListSelectionListener(event -> {
            final int row = getSelectedRow();
            if (row >= 0 && row < getRowCount() && getModel() instanceof HotSpotTableModel model) {
                lastHotSpot = model.orderOf(row);
            }
        });
        TableSpeedSearch.installOn(this);
        addMouseListener(new PopupHandler() {
            @Override
            public void invokePopup(Component component, int x, int y) {
                final int row = rowAtPoint(new Point(x, y));
                if (row < 0) {
                    return;
                }
                setRowSelectionInterval(row, row);
                ColumnMenu.show(menu(row, new Point(x, y)), component, x, y);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                super.mouseClicked(e);
                if (e.isConsumed() || e.isPopupTrigger() || e.getClickCount() != 2
                        || !SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                final int row = rowAtPoint(e.getPoint());
                if (row >= 0) {
                    open(row, true);   // a single click is autoscroll's (ResultsAutoscroll)
                }
            }
        });
        new ResultsAutoscroll().install(this);
        // Right expands a collapsed class and Left collapses an expanded one or goes from a method to its class;
        // otherwise they do what the table did
        final KeyStroke right = KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0);
        final ActionListener tableRight = getActionForKeyStroke(right);
        registerKeyboardAction(event -> right(event, tableRight), right, WHEN_FOCUSED);
        final KeyStroke left = KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0);
        final ActionListener tableLeft = getActionForKeyStroke(left);
        registerKeyboardAction(event -> left(event, tableLeft), left, WHEN_FOCUSED);
    }

    /** Without the commits that changed the files of the hot spots, which are all those of the report */
    void show(@NotNull List<HotSpotGroup> groups, boolean snapshot) {
        show(groups, snapshot, HotSpotTableModel.hasSmells(groups), ChangeFrequency.NONE);
    }

    /**
     * Replaces the rows. The Change column appears only with a snapshot, Commits and Priority only with commits
     * counted, and Smells only with some design smell. While the columns stay the same the model is reused; otherwise
     * the new model takes the expanded classes of the previous one and is sorted by its keys whose column still exists.
     * Either way the columns that stay keep their width and their order. The selected element is selected again when it
     * is still there, or the row of its class when that is collapsed.
     *
     * @param smells whether some hot spot of the report has a design smell, also when none of these groups does, as
     *               with a level chosen
     */
    void show(@NotNull List<HotSpotGroup> groups, boolean snapshot, boolean smells,
              @NotNull ChangeFrequency frequency) {
        changeRows(() -> replaceRows(groups, snapshot, smells, frequency), false);
    }

    /**
     * The commits of the hot spots shown, which are counted after they are shown: as {@link #show}, and the selected
     * row stays in view when it was, as another sort would move it.
     */
    void showFrequency(@NotNull List<HotSpotGroup> groups, boolean snapshot, boolean smells,
                       @NotNull ChangeFrequency frequency) {
        changeRows(() -> replaceRows(groups, snapshot, smells, frequency));
    }

    // The columns that the results have, whose numbers in the model are always the same. Those that the table has
    // already stay as the user left them. One that comes goes right after the one that it follows by default, wherever
    // that one is now.
    @Override
    public void createDefaultColumnsFromModel() {
        if (!(getModel() instanceof HotSpotTableModel model)) {
            super.createDefaultColumnsFromModel();
            return;
        }
        for (TableColumn column : Collections.list(getColumnModel().getColumns())) {
            if (!model.hasColumn(column.getModelIndex())) {
                release(column);
                removeColumn(column);
            }
        }
        int place = 0;
        for (int column : COLUMNS_IN_ORDER) {
            if (!model.hasColumn(column)) {
                continue;
            }
            if (convertColumnIndexToView(column) < 0) {
                addColumn(new TableColumn(column));
                configure(column);
                moveColumn(getColumnCount() - 1, place);
            }
            place = convertColumnIndexToView(column) + 1;
        }
    }

    // The columns may change while the user drags or resizes one, as when the commits are counted. The header would go
    // on with a column that the table no longer has, and fail with every movement of the mouse
    private void release(@NotNull TableColumn column) {
        final JTableHeader header = getTableHeader();
        if (header.getDraggedColumn() == column) {
            header.setDraggedColumn(null);
        }
        if (header.getResizingColumn() == column) {
            header.setResizingColumn(null);
        }
    }

    // The model sorts its own rows: the sorter only keeps the keys for the header
    @Override
    public void setModel(@NotNull TableModel model) {
        super.setModel(model);
        setRowSorter(model instanceof HotSpotTableModel hotSpots
                ? new HotSpotSortKeys(hotSpots, keys -> changeRows(() -> hotSpots.sort(keys))) : null);
    }

    /**
     * Runs a change of the rows and selects again the element that was selected, or the row of its class when that
     * is collapsed. When the selected row was in view, in a viewport that shows the table, it is scrolled to again.
     * Autoscroll does not follow that selection.
     */
    private void changeRows(@NotNull Runnable change) {
        changeRows(change, true);
    }

    // A refresh does not scroll here: the Summary keeps the position of the view and scrolls to the selection itself
    private void changeRows(@NotNull Runnable change, boolean keepInView) {
        final boolean wasInView = keepInView && isSelectionInView();
        restoreSelection(() -> {
            final int selectedRow = getSelectedRow();
            final HotSpotTableModel before = getModel() instanceof HotSpotTableModel model ? model : null;
            final MetricLevel level = before == null || selectedRow < 0 ? null : before.levelAt(selectedRow);
            final String element = before == null || selectedRow < 0 ? null : before.elementAt(selectedRow);
            change.run();
            if (level != null && getModel() instanceof HotSpotTableModel model) {
                final int row = model.rowOf(level, element);
                if (row >= 0) {
                    setRowSelectionInterval(row, row);
                }
            }
        });
        if (wasInView && getSelectedRow() >= 0) {
            scrollRectToVisible(getCellRect(getSelectedRow(), 0, true));
        }
    }

    // False in a viewport without height, as in a Summary that is not shown: its layout would put the row at the top
    // edge; also with no selection, or when the user had scrolled away from it, whom a click elsewhere must not move
    private boolean isSelectionInView() {
        final int row = getSelectedRow();
        return row >= 0 && getParent() instanceof JViewport viewport && viewport.getExtentSize().height > 0
                && getVisibleRect().intersects(getCellRect(row, 0, true));
    }

    private void replaceRows(@NotNull List<HotSpotGroup> groups, boolean snapshot, boolean smells,
                             @NotNull ChangeFrequency frequency) {
        final HotSpotTableModel previous = getModel() instanceof HotSpotTableModel model ? model : null;
        if (previous != null && previous.hasColumnsOf(snapshot, smells, frequency)) {
            previous.setGroups(groups, frequency);
        } else {
            final HotSpotTableModel model = new HotSpotTableModel(groups, snapshot, smells, frequency,
                    previous == null ? Set.of() : previous.expanded());
            if (previous != null) {
                model.sort(previous.sortKeys().stream().filter(key -> model.hasColumn(key.getColumn())).toList());
            }
            setModel(model);
        }
        // in the language of the plugin, which may have changed
        getColumnModel().getColumns().asIterator().forEachRemaining(
                column -> column.setHeaderValue(getModel().getColumnName(column.getModelIndex())));
        getTableHeader().repaint();
    }

    // A press on the arrow of a class expands or collapses it: the table neither selects the row nor opens it, also
    // when the pointer moves before the release
    @Override
    protected void processMouseEvent(MouseEvent e) {
        final boolean onArrow = (e.getID() == MouseEvent.MOUSE_PRESSED || e.getID() == MouseEvent.MOUSE_CLICKED)
                && SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger() && arrowRowAt(e.getPoint()) >= 0;
        final int row = onArrow ? arrowRowAt(e.getPoint()) : -1;
        final boolean releaseOfArrow = e.getID() == MouseEvent.MOUSE_RELEASED && arrowPressed;
        if (e.getID() == MouseEvent.MOUSE_PRESSED) {
            arrowPressed = onArrow;
        } else if (releaseOfArrow) {
            arrowPressed = false;
        }
        if (onArrow || releaseOfArrow) {
            e.consume();   // the table's mouse handler and the double click ignore it
        }
        super.processMouseEvent(e);
        // After the listeners, so that the selection kept stays the table's and autoscroll does not follow it
        if (onArrow && e.getID() == MouseEvent.MOUSE_PRESSED) {
            toggle(row);
        }
    }

    // A drag that starts on the arrow would select the rows it goes over
    @Override
    protected void processMouseMotionEvent(MouseEvent e) {
        if (arrowPressed && e.getID() == MouseEvent.MOUSE_DRAGGED) {
            e.consume();
        }
        super.processMouseMotionEvent(e);
    }

    private int arrowRowAt(@NotNull Point point) {
        final int row = rowAtPoint(point);
        final Rectangle arrow = row < 0 ? null : arrowBounds(row);
        return arrow != null && arrow.contains(point) ? row : -1;
    }

    /** @return the arrow of a class row with methods, in the coordinates of the table; null for any other row */
    @Nullable Rectangle arrowBounds(int viewRow) {
        final int column = convertColumnIndexToView(ELEMENT_COLUMN);
        if (column < 0 || viewRow < 0 || viewRow >= getRowCount() || model().methodCount(viewRow) == 0) {
            return null;
        }
        final Rectangle cell = getCellRect(viewRow, column, false);
        final Component renderer = prepareRenderer(getCellRenderer(viewRow, column), viewRow, column);
        final int left = renderer instanceof JComponent component ? component.getInsets().left : 0;
        return new Rectangle(cell.x + left, cell.y, arrowWidth(), cell.height);
    }

    private void toggle(int row) {
        final HotSpotTableModel model = model();
        changeRows(() -> model.setExpanded(row, !model.isExpanded(row)));
    }

    private void right(@NotNull ActionEvent event, @Nullable ActionListener tableAction) {
        final int row = getSelectedRow();
        if (row >= 0 && model().methodCount(row) > 0 && !model().isExpanded(row)) {
            toggle(row);
        } else if (tableAction != null) {
            tableAction.actionPerformed(event);
        }
    }

    private void left(@NotNull ActionEvent event, @Nullable ActionListener tableAction) {
        final int row = getSelectedRow();
        if (row >= 0 && model().isExpanded(row)) {
            toggle(row);
        } else if (row >= 0 && model().isChild(row)) {
            // the user's selection, which autoscroll follows
            final int group = model().groupRow(row);
            setRowSelectionInterval(group, group);
            scrollRectToVisible(getCellRect(group, 0, true));
        } else if (tableAction != null) {
            tableAction.actionPerformed(event);
        }
    }

    /**
     * Selects the hot spot after the selected row, or before it, in the order of the rows with every class expanded,
     * going round at the ends. With no row selected, as when the hot spot selected last was accepted and left the
     * rows, it goes on from the position of the hot spot selected last, where the one after it now is; without one,
     * from the first hot spot or the last one. The class of a method is expanded to show it. The row is scrolled into
     * view; autoscroll does not follow this selection, the caller opens it.
     * @return the position of the hot spot selected; null when there are none
     */
    @Nullable HotSpotPosition selectHotSpot(boolean next) {
        if (!(getModel() instanceof HotSpotTableModel model)) {
            return null;
        }
        final List<HotSpot> hotSpots = model.hotSpotsInOrder();
        if (hotSpots.isEmpty()) {
            return null;
        }
        final int selected = getSelectedRow();
        final int position;
        if (selected >= 0) {
            // a context row stands right before its first method
            final int at = model.orderOf(selected);
            final boolean context = model.hotSpotAt(selected) == null;
            position = Math.floorMod(next ? (context ? at : at + 1) : at - 1, hotSpots.size());
        } else if (lastHotSpot >= 0) {
            position = Math.floorMod(next ? lastHotSpot : lastHotSpot - 1, hotSpots.size());
        } else {
            position = next ? 0 : hotSpots.size() - 1;
        }
        final HotSpot target = hotSpots.get(position);
        restoreSelection(() -> {
            int row = model.rowOf(target.level(), target.element());
            if (model.hotSpotAt(row) != target) {
                model.setExpanded(row, true);   // a method of a collapsed class
                row = model.rowOf(target.level(), target.element());
            }
            setRowSelectionInterval(row, row);
            scrollRectToVisible(getCellRect(row, 0, true));
        });
        lastHotSpot = position;
        return new HotSpotPosition(position, hotSpots.size());
    }

    /**
     * Forgets the hot spot selected last, as the rows become those of another level: with no row selected, Next Hot
     * Spot and Previous Hot Spot start again from the first hot spot or the last one.
     */
    void forgetHotSpotPosition() {
        lastHotSpot = -1;
    }

    // For tests: what Show in Table of the menu of a row does
    boolean showInTable(int viewRow) {
        return showInTable.test(model().levelAt(viewRow), model().elementAt(viewRow));
    }

    // The items act on the element of the row, wherever it is when they run: the rows may change while the menu is open
    @NotNull DefaultActionGroup menu(int viewRow, @NotNull Point point) {
        final MetricLevel level = model().levelAt(viewRow);
        final String element = model().elementAt(viewRow);
        final DefaultActionGroup menu = new DefaultActionGroup();
        menu.add(DumbAwareAction.create(MetroBundle.message("summary.show.in.table"), event -> {
            if (!showInTable.test(level, element)) {
                warnNotInTable(point);
            }
        }));
        menu.add(CopyAction.create(this));
        menu.add(CopyAsMarkdownAction.selection(this));
        menu.add(CopyAsMarkdownAction.all(this));
        final HotSpot hotSpot = hotSpotAt(viewRow);
        if (acceptances != null && acceptances.isAvailable() && hotSpot != null) {
            // the values of the element beyond a threshold that the Summary shows
            menu.addSeparator();
            menu.addAll(acceptances.items((String) model().getValueAt(viewRow, ELEMENT_COLUMN), hotSpot.element(), hotSpot.crossings(),
                    hotSpot.crossings().stream().map(Crossing::metric).toList()));
        }
        if (model().isNested()) {
            menu.addSeparator();
            menu.add(DumbAwareAction.create(MetroBundle.message("expand.all"),
                    event -> changeRows(() -> model().expandAll())));
            menu.add(DumbAwareAction.create(MetroBundle.message("collapse.all"),
                    event -> changeRows(() -> model().collapseAll())));
        }
        return menu;
    }

    private void warnNotInTable(@NotNull Point point) {
        JBPopupFactory.getInstance()
                .createHtmlTextBalloonBuilder(MetroBundle.message("charts.navigate.missing"), MessageType.WARNING, null)
                .setFadeoutTime(BALLOON_FADEOUT_MS)
                .createBalloon()
                .show(new RelativePoint(this, point), Balloon.Position.above);
    }

    @Override
    protected @NotNull String cellText(int viewRow, int viewColumn) {
        return cellText(model(), viewRow, convertColumnIndexToModel(viewColumn));
    }

    // The model sorts its own rows: a view row is a model row
    private static @NotNull String cellText(@NotNull HotSpotTableModel model, int row, int column) {
        final Object value = model.getValueAt(row, column);
        return switch (column) {
            case SEVERITY_COLUMN -> value instanceof Severity severity
                    ? MetroBundle.message(severity == Severity.ERROR ? "summary.severity.error"
                            : "summary.severity.warning")
                    : "";
            case EXCESS_COLUMN -> {
                final HotSpot hotSpot = model.hotSpotAt(row);
                final Crossing crossing = hotSpot == null ? null : hotSpot.mostExceeded();
                yield crossing == null ? "" : HotSpotTexts.excess(crossing);
            }
            case COMMITS_COLUMN -> FrequencyTexts.commits((Integer) value);
            case PRIORITY_COLUMN -> FrequencyTexts.priority((Double) value);
            default -> value == null ? "" : value.toString();
        };
    }

    /** @param heading the line that Copy as Markdown puts above the rows, read when it copies */
    void setMarkdownHeading(@NotNull Supplier<@Nullable String> heading) {
        markdownHeading = heading;
    }

    @Override
    protected @Nullable String markdownHeading() {
        return markdownHeading.get();
    }

    @Override
    protected @NotNull IntFunction<@NotNull String> markdownColumn(int viewColumn) {
        return markdownColumn(model(), viewColumn);
    }

    // The severity has an icon in the table and its marker with the word in Markdown
    private @NotNull IntFunction<@NotNull String> markdownColumn(@NotNull HotSpotTableModel model, int viewColumn) {
        final int column = convertColumnIndexToModel(viewColumn);
        if (column != SEVERITY_COLUMN) {
            return row -> cellText(model, row, column);
        }
        return row -> {
            final String text = cellText(model, row, column);
            return model.getValueAt(row, column) instanceof Severity severity && severity.isProblem()
                    ? MarkdownTable.mark(severity) + ' ' + text : text;
        };
    }

    /**
     * Called in the EDT.
     * @return every hot spot of the Summary as a Markdown table under the global line, as Copy All as Markdown puts it:
     * the rows the table would show with every class expanded, so the methods of a collapsed class too, under their
     * class, in the order of the table ({@link HotSpotTableModel#hotSpotsInOrder}); the visible columns in their
     * order. The classes the table has expanded stay as they are.
     */
    @NotNull String allAsMarkdown() {
        final HotSpotTableModel all = model().expandedCopy();
        return TableMarkdown.of(this, IntStream.range(0, all.getRowCount()).toArray(),
                column -> markdownColumn(all, column));
    }

    @Override
    protected boolean isNumberColumn(int viewColumn) {
        final int column = convertColumnIndexToModel(viewColumn);
        return column == EXCESS_COLUMN || column == COUNT_COLUMN || column == COMMITS_COLUMN
                || column == PRIORITY_COLUMN;
    }

    @Override
    protected @Nullable Supplier<@Nullable Navigatable> locate(int viewRow) {
        return viewRow < 0 || viewRow >= getRowCount() ? null
                : locate.apply(model().levelAt(viewRow), model().elementAt(viewRow));
    }

    private HotSpotTableModel model() {
        return (HotSpotTableModel) getModel();
    }

    private @Nullable HotSpot hotSpotAt(int viewRow) {
        return model().hotSpotAt(viewRow);
    }

    // The width of the arrows of the classes; the rows without one keep it, so that the names align
    private static int arrowWidth() {
        return Math.max(UIUtil.getTreeCollapsedIcon().getIconWidth(), UIUtil.getTreeExpandedIcon().getIconWidth());
    }

    private static int arrowHeight() {
        return Math.max(UIUtil.getTreeCollapsedIcon().getIconHeight(), UIUtil.getTreeExpandedIcon().getIconHeight());
    }

    // The column of that number, wherever it is
    private TableColumn column(int number) {
        return getColumnModel().getColumn(convertColumnIndexToView(number));
    }

    // The width and the renderer of a column that comes
    private void configure(int number) {
        switch (number) {
            case SEVERITY_COLUMN -> configureSeverityColumn();
            case ELEMENT_COLUMN -> configureElementColumn();
            case LEVEL_COLUMN -> column(LEVEL_COLUMN).setPreferredWidth(JBUI.scale(95));
            case SMELLS_COLUMN -> configureSmellsColumn();
            case EXCESS_COLUMN -> configureExcessColumn();
            case COMMITS_COLUMN -> configureCommitsColumn();
            case PRIORITY_COLUMN -> configurePriorityColumn();
            case COUNT_COLUMN -> column(COUNT_COLUMN).setPreferredWidth(JBUI.scale(90));
            case EXPLANATION_COLUMN -> configureExplanationColumn();
            default -> {
                // Change, as the table makes it
            }
        }
    }

    private void configureSeverityColumn() {
        column(SEVERITY_COLUMN).setPreferredWidth(JBUI.scale(24));
        column(SEVERITY_COLUMN).setMaxWidth(JBUI.scale(28));
        column(SEVERITY_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                // the renderer is reused: a context row clears what the previous row left
                if (value == null) {
                    setText("");
                    setIcon(null);
                    setToolTipText(null);
                    getAccessibleContext().setAccessibleName(null);
                    return;
                }
                final boolean error = value == Severity.ERROR;
                final String text = MetroBundle.message(error ? "summary.severity.error" : "summary.severity.warning");
                setText("");
                setIcon(error ? AllIcons.General.Error : AllIcons.General.Warning);
                setToolTipText(text);
                // A JTable cell is read through the renderer's accessible name
                getAccessibleContext().setAccessibleName(text);
            }
        });
    }

    private void configureElementColumn() {
        column(ELEMENT_COLUMN).setPreferredWidth(JBUI.scale(320));
        column(ELEMENT_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            // A long name is cut at the start, with the whole name in the tooltip and the accessible name. A method is
            // shown inside its class, one level in; a class with methods has an arrow
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                final HotSpotTableModel model = model();
                final String whole = value == null ? "" : value.toString();
                final int methods = model.methodCount(row);
                final boolean expanded = model.isExpanded(row);
                Icon icon = null;
                if (model.isNested()) {
                    icon = methods == 0 ? EmptyIcon.create(arrowWidth(), arrowHeight())
                            : expanded ? UIUtil.getTreeExpandedIcon() : UIUtil.getTreeCollapsedIcon();
                    if (model.isChild(row)) {
                        setBorder(BorderFactory.createCompoundBorder(getBorder(),
                                new EmptyBorder(0, arrowWidth() + getIconTextGap(), 0, 0)));
                    }
                }
                setIcon(icon);
                final Insets insets = getInsets();
                final int iconWidth = icon == null ? 0 : icon.getIconWidth() + getIconTextGap();
                final int width = MetricCellRenderer.cellWidth(table, column) - insets.left - insets.right - iconWidth;
                final String shown = LeftEllipsis.fit(model.shownName(row), width,
                        getFontMetrics(getFont())::stringWidth);
                setText(shown);
                LiteralText.setToolTip(this, shown.equals(whole) ? null : whole);
                getAccessibleContext().setAccessibleName(methods > 0
                        ? HotSpotTexts.groupName(whole, expanded, methods) : whole);
                return this;
            }
        });
    }

    private void configureExcessColumn() {
        column(EXCESS_COLUMN).setPreferredWidth(JBUI.scale(80));
        column(EXCESS_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            // The excess of the worst metric, with the crossing that gives it in the tooltip, and the method that gives
            // a class its place when it is not its own excess
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                final HotSpot hotSpot = hotSpotAt(row);
                final Crossing crossing = hotSpot == null ? null : hotSpot.mostExceeded();
                // empty for a context row
                setText(crossing == null ? "" : HotSpotTexts.excess(crossing));
                setHorizontalAlignment(RIGHT);
                final String tooltip = crossing == null ? null : HotSpotTexts.crossing(crossing);
                LiteralText.setToolTip(this, withPlacingMethod(tooltip, row, EXCESS_COLUMN,
                        method -> HotSpotTexts.excess(method.mostExceeded())));
                return this;
            }
        });
    }

    // The tooltip of a number, null for an empty cell, and the method that gives the row its place in the sort by the
    // column when it is not the number, with the value of that method
    private @NotNull List<String> withPlacingMethod(@Nullable String tooltip, int row, int column,
                                                    @NotNull Function<HotSpot, String> value) {
        final List<String> lines = new ArrayList<>(2);
        if (tooltip != null) {
            lines.add(tooltip);
        }
        final HotSpot method = model().placingMethodAt(row, column);
        if (method != null) {
            lines.add(HotSpotTexts.placedByMethod(HotSpotGroups.nameIn(method.element(), model().elementAt(row)),
                    value.apply(method)));
        }
        return lines;
    }

    private void configureExplanationColumn() {
        // The Smells take their width from the longest texts, so that they do not cut the numbers and the headers
        column(EXPLANATION_COLUMN).setPreferredWidth(
                JBUI.scale(EXPLANATION_WIDTH - (model().hasColumn(SMELLS_COLUMN) ? SMELLS_WIDTH : 0)));
        column(EXPLANATION_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                super.setValue(value);
                LiteralText.setToolTip(this, value == null ? null : value.toString());
            }
        });
    }

    // The names of the smells, with the values that show each one in the tooltip, a line for each
    private void configureSmellsColumn() {
        column(SMELLS_COLUMN).setPreferredWidth(JBUI.scale(SMELLS_WIDTH));
        column(SMELLS_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                LiteralText.setToolTip(this, model().smellExplanationsAt(row));
                return this;
            }
        });
    }

    // The tooltip says what the number is: the commits are those of the file, not of the element
    private void configureCommitsColumn() {
        column(COMMITS_COLUMN).setPreferredWidth(JBUI.scale(92));
        column(COMMITS_COLUMN).setCellRenderer(new NumberCellRenderer() {
            @Override
            @NotNull List<String> tooltip(int row, @Nullable HotSpot hotSpot, @NotNull ChangeFrequency frequency) {
                final String meaning = hotSpot == null ? null : FrequencyTexts.commitsMeaning(frequency);
                return meaning == null ? List.of() : List.of(meaning);
            }
        });
    }

    // The tooltip says where the number comes from and, for a class, the method that gives it its place when it is not
    // its own priority
    private void configurePriorityColumn() {
        column(PRIORITY_COLUMN).setPreferredWidth(JBUI.scale(80));
        column(PRIORITY_COLUMN).setCellRenderer(new NumberCellRenderer() {
            @Override
            @NotNull List<String> tooltip(int row, @Nullable HotSpot hotSpot, @NotNull ChangeFrequency frequency) {
                final String tooltip = hotSpot == null ? null : FrequencyTexts.priorityOf(hotSpot, frequency);
                return withPlacingMethod(tooltip, row, PRIORITY_COLUMN,
                        method -> FrequencyTexts.priority(frequency.priorityOf(method)));
            }
        });
    }

    // A number of a hot spot as Copy writes it, to the right; empty when it has none
    private abstract class NumberCellRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            final HotSpot hotSpot = value == null ? null : hotSpotAt(row);
            setText(cellText(row, column));
            setHorizontalAlignment(RIGHT);
            LiteralText.setToolTip(this, tooltip(row, hotSpot, model().frequency()));
            return this;
        }

        /** @param hotSpot the one of the row; null when its cell is empty */
        abstract @NotNull List<String> tooltip(int row, @Nullable HotSpot hotSpot, @NotNull ChangeFrequency frequency);
    }
}
