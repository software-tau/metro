package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.IconLoader;
import com.intellij.pom.Navigatable;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.SimpleTextAttributes;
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
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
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
    private static final int MAX_SMELLS_WIDTH = 260;
    // How much of its color keeps the icon of a severity that is that of a method, not of the class of the row
    private static final float METHOD_ICON_ALPHA = 0.5f;
    // The cells have less padding than the headers: with this much more, the numbers end where their header does and do
    // not touch the text of the next column, which starts where its header does
    private static final int CELL_PADDING = 6;
    // The width down to which Element and Explanation make room for the headers of the other columns
    private static final int LONG_TEXT_FLOOR = 150;
    // Element keeps whole the names of the classes up to this width, which the Explanation gives
    private static final int MAX_NAME_FLOOR = 240;
    // The columns from left to right by default, those that the results have
    private static final int[] COLUMNS_IN_ORDER = {SEVERITY_COLUMN, ELEMENT_COLUMN, LEVEL_COLUMN, SMELLS_COLUMN,
            EXCESS_COLUMN, COMMITS_COLUMN, PRIORITY_COLUMN, COUNT_COLUMN, EXPLANATION_COLUMN, CHANGE_COLUMN};

    private final BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate;
    private final BiPredicate<MetricLevel, String> showInTable;
    private final @Nullable AcceptanceActions acceptances;
    private final @Nullable BiConsumer<String, Crossing> explain;
    // What the menu of a hot spot offers of its metrics besides explaining them: Charts... and Evolution...
    private Function<HotSpot, List<AnAction>> metricItems = hotSpot -> List.of();
    // The line that Copy as Markdown puts above the rows: the global line of the Summary
    private Supplier<@Nullable String> markdownHeading = () -> null;
    // The last press was on an arrow and the button is still down
    private boolean arrowPressed = false;
    // The position among the hot spots of the row selected last, by the user or by Next Hot Spot and Previous Hot Spot,
    // kept once it leaves the rows; -1 for none
    private int lastHotSpot = -1;
    // The sort the user chose, with the keys of the columns that the results do not have, or not yet, as Priority until
    // the commits are counted: it applies up to the first of those keys, as the ones after it only break its ties
    private List<RowSorter.SortKey> chosenSort = List.of();
    private Consumer<@NotNull String> sortChosen = sort -> {
    };
    private final TableCellRenderer headerRenderer = new ExplainedHeader();
    // The width that shows whole the longest cell of the columns whose cut text would be another number, none or another
    // name, Excess, Smells and Element, by the number of the column; worked out when the rows change
    private final Map<Integer, Integer> contentWidths = new HashMap<>();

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
        this(locate, showInTable, acceptances, null);
    }

    /**
     * @param explain shows the explanation of the metric of a value beyond a threshold, for the element of the name
     *                given, the one of its row: what the items of the menu of a hot spot that explain its metrics do;
     *                null for none
     */
    HotSpotTable(@NotNull BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate,
                 @NotNull BiPredicate<MetricLevel, String> showInTable, @Nullable AcceptanceActions acceptances,
                 @Nullable BiConsumer<String, Crossing> explain) {
        this.locate = locate;
        this.showInTable = showInTable;
        this.acceptances = acceptances;
        this.explain = explain;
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

    /**
     * Starts with a sort, the one the user chose last in a Summary, and tells each one chosen here from then on. A
     * column of the sort that the results do not have yet sorts the rows once it comes.
     *
     * @param sort   as {@link HotSpotSortKeys#format} writes it, empty for the initial order
     * @param chosen is given the sort in the same form
     */
    void rememberSort(@NotNull String sort, @NotNull Consumer<@NotNull String> chosen) {
        chosenSort = HotSpotSortKeys.parse(sort);
        sortChosen = chosen;
    }

    /** Without the commits that changed the files of the hot spots, which are all those of the report */
    void show(@NotNull List<HotSpotGroup> groups, boolean snapshot) {
        show(groups, snapshot, HotSpotTableModel.hasSmells(groups), ChangeFrequency.NONE);
    }

    /**
     * Replaces the rows. The Change column appears only with a snapshot, Commits and Priority only with commits
     * counted, and Smells only with some design smell. While the columns stay the same the model is reused; otherwise
     * the new model takes the expanded classes of the previous one and is sorted by the keys the user chose, up to the
     * first one whose column does not exist. Either way the columns that stay keep their width and their order. The
     * selected element is selected again when it is still there, or the row of its class when that is collapsed.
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
                ? new HotSpotSortKeys(hotSpots, keys -> {
                    chosenSort = keys;
                    changeRows(() -> hotSpots.sort(keys));
                    sortChosen.accept(HotSpotSortKeys.format(keys));
                }) : null);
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
            measureContents(previous);
        } else {
            final HotSpotTableModel model = new HotSpotTableModel(groups, snapshot, smells, frequency,
                    previous == null ? Set.of() : previous.expanded());
            model.sort(chosenSort.stream().takeWhile(key -> model.hasColumn(key.getColumn())).toList());
            measureContents(model);   // before its columns are made
            setModel(model);
        }
        // in the language of the plugin, which may have changed
        getColumnModel().getColumns().asIterator().forEachRemaining(
                column -> column.setHeaderValue(getModel().getColumnName(column.getModelIndex())));
        getTableHeader().repaint();
    }

    // The longest texts of Excess, of Smells and of Element, among those of the rows that are not inside another
    private void measureContents(@NotNull HotSpotTableModel model) {
        contentWidths.clear();
        final FontMetrics metrics = getFontMetrics(getFont());
        for (int column : new int[]{EXCESS_COLUMN, SMELLS_COLUMN}) {
            if (!model.hasColumn(column)) {
                continue;
            }
            final int widest = IntStream.range(0, model.getRowCount()).filter(row -> !model.isChild(row))
                    .mapToObj(row -> column == EXCESS_COLUMN
                            ? HotSpotTexts.excess(model.shownAt(row).mostExceeded()) : cellText(model, row, column))
                    .mapToInt(metrics::stringWidth).max().orElse(0);
            // the padding of the cell, on both sides, and the spacing between cells
            contentWidths.put(column, widest + JBUI.scale(2 * CELL_PADDING) + getColumnModel().getColumnMargin());
        }
        // The longest name of a class or a method without what goes before it, after its arrow: cut inside, it could be
        // that of another one
        final int longestName = IntStream.range(0, model.getRowCount()).filter(row -> !model.isChild(row))
                .mapToObj(row -> LeftEllipsis.shortest(model.shownName(row)))
                .mapToInt(metrics::stringWidth).max().orElse(0);
        final int arrow = model.isNested() ? arrowWidth() + new JLabel().getIconTextGap() : 0;
        contentWidths.put(ELEMENT_COLUMN,
                longestName + arrow + JBUI.scale(2 * CELL_PADDING) + getColumnModel().getColumnMargin());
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
        menu.add(new JumpToSourceAction());
        menu.add(DumbAwareAction.create(MetroBundle.message("summary.show.in.table"), event -> {
            if (!showInTable.test(level, element)) {
                warnNotInTable(point);
            }
        }));
        final HotSpot hotSpot = hotSpotAt(viewRow);
        if (hotSpot != null) {
            menu.addAll(metricItems.apply(hotSpot));
        }
        if (explain != null && hotSpot != null) {
            addExplanations(menu, (String) model().getValueAt(viewRow, ELEMENT_COLUMN), hotSpot.crossings());
        }
        menu.add(CopyAction.create(this));
        menu.add(CopyAsMarkdownAction.selection(this));
        menu.add(CopyAsMarkdownAction.all(this));
        if (acceptances != null && acceptances.isAvailable()) {
            menu.addSeparator();
            menu.addAll(acceptanceItems(acceptances, viewRow));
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

    // Those of the values of the element beyond a threshold that the Summary shows and, for a class with methods, the
    // one that accepts them all, which is the only one when the class is there only for its methods
    private @NotNull List<AnAction> acceptanceItems(@NotNull AcceptanceActions acceptances, int viewRow) {
        final String name = (String) model().getValueAt(viewRow, ELEMENT_COLUMN);
        final HotSpot hotSpot = hotSpotAt(viewRow);
        final List<HotSpot> methods = model().methodsAt(viewRow);
        final List<AnAction> items = new ArrayList<>(3);
        if (hotSpot != null) {
            items.addAll(acceptances.items(name, hotSpot.element(), hotSpot.crossings(),
                    hotSpot.crossings().stream().map(Crossing::metric).toList()));
        }
        if (!methods.isEmpty()) {
            items.add(hotSpot == null ? 0 : 1, acceptances.withMethods(name, hotSpot, methods));   // after Accept...
        }
        return items;
    }

    // The explanation of each metric the row has beyond a threshold, with the value it has there: of one, an item that
    // names it ("Explain CBO"); of several, the items of a submenu, each with the full name of its metric
    private void addExplanations(@NotNull DefaultActionGroup menu, @NotNull String element,
                                 @NotNull List<Crossing> crossings) {
        if (crossings.size() == 1) {
            final Crossing crossing = crossings.get(0);
            menu.add(new ExplainAction(MetroBundle.message("ui.explanation.open-action.metric",
                    crossing.metric().getAbbreviation()), element, crossing));
            return;
        }
        final DefaultActionGroup metrics = new DefaultActionGroup();
        metrics.setPopup(true);
        metrics.getTemplatePresentation().setText(MetroBundle.message("ui.explanation.open-action"));
        for (Crossing crossing : crossings) {
            metrics.add(new ExplainAction(MetroBundle.message("summary.joined",
                    crossing.metric().getAbbreviation(), crossing.metric().getDisplayName()), element, crossing));
        }
        menu.add(metrics);
    }

    // Explains the metric of a value of the row beyond a threshold, as the row had it when the menu was opened
    private final class ExplainAction extends DumbAwareAction {

        private final String element;
        private final Crossing crossing;

        ExplainAction(@NotNull String text, @NotNull String element, @NotNull Crossing crossing) {
            super();
            this.element = element;
            this.crossing = crossing;
            // The names of metrics are not mnemonics
            getTemplatePresentation().setText(text, false);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            if (explain != null) {
                explain.accept(element, crossing);
            }
        }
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
            case SEVERITY_COLUMN -> value instanceof Severity severity ? HotSpotTexts.severity(severity) : "";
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

    /** @param items gives the items of the menu of a hot spot about its metrics: Charts... and Evolution... */
    void setMetricItems(@NotNull Function<HotSpot, List<AnAction>> items) {
        metricItems = items;
    }

    /** @return the hot spot of the selected row; null without one, or when the row is there only for its methods */
    @Nullable HotSpot selectedHotSpot() {
        final int row = getSelectedRow();
        return row >= 0 && getModel() instanceof HotSpotTableModel model ? model.hotSpotAt(row) : null;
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

    // The header, the width and the renderer of a column that comes
    private void configure(int number) {
        column(number).setHeaderRenderer(headerRenderer);
        switch (number) {
            case SEVERITY_COLUMN -> configureSeverityColumn();
            case ELEMENT_COLUMN -> configureElementColumn();
            case LEVEL_COLUMN -> column(LEVEL_COLUMN).setPreferredWidth(JBUI.scale(95));
            case SMELLS_COLUMN -> configureSmellsColumn();
            case EXCESS_COLUMN -> configureExcessColumn();
            case COMMITS_COLUMN -> configureCommitsColumn();
            case PRIORITY_COLUMN -> configurePriorityColumn();
            case COUNT_COLUMN -> configureCountColumn();
            case EXPLANATION_COLUMN -> configureExplanationColumn();
            default -> {
                // Change, as the table makes it
            }
        }
        if (number != SEVERITY_COLUMN) {
            // the whole header, with room for the arrow of the sort
            final TableColumn column = column(number);
            column.setPreferredWidth(Math.max(column.getPreferredWidth(), headerWidth(column) + sortArrowWidth()));
        }
    }

    // What the arrow of the sort, an icon after the text, adds to the width of a header
    private static int sortArrowWidth() {
        final Icon arrow = UIManager.getIcon("Table.descendingSortIcon");
        return new JLabel().getIconTextGap()
                + (arrow != null ? arrow : AllIcons.General.ArrowDown).getIconWidth();
    }

    // The width that the header of a column needs to show it whole, as it is now: with the arrow if it has it
    private int headerWidth(@NotNull TableColumn column) {
        return headerRenderer.getTableCellRendererComponent(this, column.getHeaderValue(), false, false, -1,
                convertColumnIndexToView(column.getModelIndex())).getPreferredSize().width;
    }

    /**
     * When the columns do not fit, a table takes width from all of them, so that the headers of the numbers are cut
     * while Element and Explanation still have width to give. Here a column keeps the width of its header, and Excess
     * and Smells that of their cells, unless the user made it narrower; when not even that fits, see
     * {@link #takeWhatDoesNotFit}.
     */
    @Override
    public void doLayout() {
        if (!(getModel() instanceof HotSpotTableModel)) {
            super.doLayout();
            return;
        }
        final List<TableColumn> columns = Collections.list(getColumnModel().getColumns());
        if (getTableHeader().getResizingColumn() != null) {
            super.doLayout();
            // the widths that the user sees are the ones to keep: a table would keep them scaled to what it prefers
            columns.forEach(column -> column.setPreferredWidth(column.getWidth()));
            return;
        }
        final int[] floors = columns.stream().mapToInt(this::floorOf).toArray();
        final int[] minimums = columns.stream().mapToInt(TableColumn::getMinWidth).toArray();
        takeWhatDoesNotFit(columns, floors);
        for (int i = 0; i < floors.length; i++) {
            columns.get(i).setMinWidth(Math.max(minimums[i], floors[i]));
        }
        try {
            super.doLayout();
        } finally {
            for (int i = 0; i < minimums.length; i++) {
                columns.get(i).setMinWidth(minimums[i]);
            }
        }
    }

    // Takes from the floors what the table has no room for: first from the Explanation, down to its header, and then
    // from every column in proportion but the icon and Element, which keeps up to half of the table. A header that is
    // cut has its tooltip, while the name of a class cut inside could be that of another one
    private void takeWhatDoesNotFit(@NotNull List<TableColumn> columns, int @NotNull [] floors) {
        final int missing = IntStream.of(floors).sum() - getWidth();
        if (missing <= 0) {
            return;
        }
        final int explanation = convertColumnIndexToView(EXPLANATION_COLUMN);
        floors[explanation] = Math.max(Math.min(floors[explanation], headerWidth(columns.get(explanation))),
                floors[explanation] - missing);
        final int icon = convertColumnIndexToView(SEVERITY_COLUMN);
        final int element = convertColumnIndexToView(ELEMENT_COLUMN);
        final int width = getWidth() - floors[icon];
        final int others = IntStream.of(floors).sum() - floors[icon] - floors[element];
        floors[element] = Math.min(floors[element], Math.max(width / 2, width - others));
        final double share = Math.min(1, (width - floors[element]) / (double) Math.max(1, others));
        for (int i = 0; i < floors.length; i++) {
            if (i != icon && i != element) {
                floors[i] = (int) (floors[i] * share);
            }
        }
    }

    private int floorOf(@NotNull TableColumn column) {
        return Math.min(column.getPreferredWidth(), switch (column.getModelIndex()) {
            case SEVERITY_COLUMN -> column.getPreferredWidth();   // its icon
            case ELEMENT_COLUMN -> Math.max(JBUI.scale(LONG_TEXT_FLOOR), Math.min(JBUI.scale(MAX_NAME_FLOOR),
                    contentWidths.getOrDefault(ELEMENT_COLUMN, 0)));
            case EXPLANATION_COLUMN -> JBUI.scale(LONG_TEXT_FLOOR);
            default -> Math.max(headerWidth(column), contentWidths.getOrDefault(column.getModelIndex(), 0));
        });
    }

    // The header of a column as the look and feel paints it, over its numbers when it has them, with a tooltip that says
    // what the column is
    private final class ExplainedHeader implements TableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            final Component header = getTableHeader().getDefaultRenderer()
                    .getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (header instanceof JComponent component) {
                // the component is that of every header: each one replaces the tooltip of the last
                LiteralText.setToolTip(component,
                        column < 0 ? List.of() : headerTooltip(convertColumnIndexToModel(column)));
            }
            if (header instanceof JLabel label) {
                if (column >= 0 && convertColumnIndexToModel(column) == ELEMENT_COLUMN && isInInitialOrder()) {
                    label.setText(HeaderRenderer.worstFirst(label.getText()));
                }
                label.setHorizontalAlignment(column >= 0 && isNumberColumn(column)
                        ? SwingConstants.RIGHT : SwingConstants.LEFT);
            }
            return header;
        }
    }

    private boolean isInInitialOrder() {
        return getRowSorter() == null || getRowSorter().getSortKeys().isEmpty();
    }

    // What the column is and, when the next click on its header gives the initial order back, that it does
    private @NotNull List<String> headerTooltip(int number) {
        final String meaning = switch (number) {
            case SEVERITY_COLUMN -> MetroBundle.message("summary.header.severity");
            case ELEMENT_COLUMN -> MetroBundle.message("summary.header.element");
            case LEVEL_COLUMN -> MetroBundle.message("summary.header.category");
            case SMELLS_COLUMN -> MetroBundle.message("summary.header.smells");
            case EXCESS_COLUMN -> MetroBundle.message("summary.header.excess");
            case COMMITS_COLUMN -> FrequencyTexts.commitsMeaning(model().frequency());
            case PRIORITY_COLUMN -> MetroBundle.message("summary.header.priority");
            case COUNT_COLUMN -> MetroBundle.message("summary.header.count");
            case EXPLANATION_COLUMN -> MetroBundle.message("summary.header.explanation");
            default -> MetroBundle.message("summary.header.change");   // CHANGE_COLUMN
        };
        final List<String> lines = new ArrayList<>(2);
        if (meaning != null) {
            lines.add(meaning);
        }
        if (getRowSorter() instanceof HotSpotSortKeys sort && sort.nextClickClears(number)) {
            lines.add(MetroBundle.message("summary.header.initial-order"));
        }
        return lines;
    }

    private void configureSeverityColumn() {
        column(SEVERITY_COLUMN).setPreferredWidth(JBUI.scale(24));
        column(SEVERITY_COLUMN).setMaxWidth(JBUI.scale(28));
        column(SEVERITY_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, null, isSelected, hasFocus, row, column);
                final HotSpot shown = model().shownAt(row);
                final HotSpot own = hotSpotAt(row);
                // The one of a method only when it is worse than that of the class
                final boolean ofMethod = own == null || shown.severity().compareTo(own.severity()) > 0;
                final HotSpot hotSpot = ofMethod ? shown : own;
                final String text = ofMethod ? HotSpotTexts.ofMethod(HotSpotTexts.severity(shown), nameInRow(shown, row))
                        : HotSpotTexts.severity(hotSpot);
                final Icon icon = severityIcon(hotSpot);
                setIcon(ofMethod ? IconLoader.getTransparentIcon(icon, METHOD_ICON_ALPHA) : icon);
                LiteralText.setToolTip(this, text);
                // A JTable cell is read through the renderer's accessible name
                getAccessibleContext().setAccessibleName(text);
                return this;
            }
        });
    }

    // In gray when every value of the row beyond a threshold is accepted: the ones in color are what is left to look at
    private static @NotNull Icon severityIcon(@NotNull HotSpot hotSpot) {
        final Icon icon = hotSpot.severity() == Severity.ERROR ? AllIcons.General.Error : AllIcons.General.Warning;
        return hotSpot.isAccepted() ? IconLoader.getDisabledIcon(icon) : icon;
    }

    // The name of a method inside the class of the row
    private @NotNull String nameInRow(@NotNull HotSpot method, int row) {
        return HotSpotGroups.nameIn(method.element(), model().elementAt(row));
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
        column(EXCESS_COLUMN).setPreferredWidth(
                Math.max(JBUI.scale(80), contentWidths.getOrDefault(EXCESS_COLUMN, 0)));
        // The excess of the worst metric, with the crossing that gives it in the tooltip
        column(EXCESS_COLUMN).setCellRenderer(new NumberCellRenderer() {
            @Override
            @NotNull String text(@NotNull HotSpot shown, int row) {
                return HotSpotTexts.excess(shown.mostExceeded());
            }

            @Override
            @NotNull List<String> tooltip(int row, @NotNull HotSpot shown) {
                return ownThenMethod(row, hotSpot -> HotSpotTexts.crossing(hotSpot.mostExceeded()));
            }
        });
    }

    // What says where a number of the row comes from and, when the row shows that of a method, what says it of the method
    private @NotNull List<String> ownThenMethod(int row, @NotNull Function<HotSpot, @Nullable String> meaning) {
        final List<String> lines = new ArrayList<>(2);
        final HotSpot own = hotSpotAt(row);
        final String ownMeaning = own == null ? null : meaning.apply(own);
        if (ownMeaning != null) {
            lines.add(ownMeaning);
        }
        final HotSpot method = model().placingMethodAt(row);
        final String ofMethod = method == null ? null : meaning.apply(method);
        if (ofMethod != null) {
            lines.add(HotSpotTexts.ofWorstMethod(nameInRow(method, row), ofMethod));
        }
        return lines;
    }

    private void configureCountColumn() {
        // Empty for a class that is here only for its methods: it has no metric beyond a threshold
        column(COUNT_COLUMN).setCellRenderer(new NumberCellRenderer() {
            @Override
            @NotNull String text(@NotNull HotSpot shown, int row) {
                return cellText(row, convertColumnIndexToView(COUNT_COLUMN));
            }

            @Override
            boolean isOfMethod(int row) {
                return false;
            }
        });
    }

    private void configureExplanationColumn() {
        // The Smells take their width from the longest texts, so that they do not cut the numbers and the headers
        column(EXPLANATION_COLUMN).setPreferredWidth(
                JBUI.scale(EXPLANATION_WIDTH - (model().hasColumn(SMELLS_COLUMN) ? SMELLS_WIDTH : 0)));
        column(EXPLANATION_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            // The cell names each metric by its abbreviation; the tooltip, by its full name, a line for each
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setBorder(BorderFactory.createCompoundBorder(getBorder(), JBUI.Borders.emptyLeft(CELL_PADDING)));
                LiteralText.setToolTip(this, model().explanationLinesAt(row));
                return this;
            }
        });
    }

    // The names of the smells, with the values that show each one in the tooltip, a line for each
    private void configureSmellsColumn() {
        column(SMELLS_COLUMN).setPreferredWidth(Math.max(JBUI.scale(SMELLS_WIDTH),
                Math.min(JBUI.scale(MAX_SMELLS_WIDTH), contentWidths.getOrDefault(SMELLS_COLUMN, 0))));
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
            @NotNull String text(@NotNull HotSpot shown, int row) {
                return FrequencyTexts.commits(model().frequency().commitsOf(shown));
            }

            @Override
            boolean isOfMethod(int row) {
                return hotSpotAt(row) == null;   // the file of a class is that of its methods
            }

            @Override
            @NotNull List<String> tooltip(int row, @NotNull HotSpot shown) {
                final String meaning = model().frequency().commitsOf(shown) == null ? null
                        : FrequencyTexts.commitsMeaning(model().frequency());
                return meaning == null ? List.of() : List.of(meaning);
            }
        });
    }

    // The tooltip says where the number comes from
    private void configurePriorityColumn() {
        column(PRIORITY_COLUMN).setPreferredWidth(JBUI.scale(80));
        column(PRIORITY_COLUMN).setCellRenderer(new NumberCellRenderer() {
            @Override
            @NotNull String text(@NotNull HotSpot shown, int row) {
                return FrequencyTexts.priority(model().frequency().priorityOf(shown));
            }

            @Override
            @NotNull List<String> tooltip(int row, @NotNull HotSpot shown) {
                return ownThenMethod(row, hotSpot -> FrequencyTexts.priorityOf(hotSpot, model().frequency()));
            }
        });
    }

    /**
     * A number of the hot spot that gives the row its place ({@link HotSpotTableModel#shownAt}), to the right, where its
     * header ends. In gray when it is that of a method, as the row is of its class: Copy leaves it out.
     */
    private abstract class NumberCellRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            setForeground(null);   // the renderer is reused: the color of the previous row goes
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            final HotSpot shown = model().shownAt(row);
            setText(text(shown, row));
            setHorizontalAlignment(RIGHT);
            setBorder(BorderFactory.createCompoundBorder(getBorder(), JBUI.Borders.emptyRight(CELL_PADDING)));
            if (!isSelected && isOfMethod(row)) {
                super.setForeground(SimpleTextAttributes.GRAYED_ATTRIBUTES.getFgColor());
            }
            LiteralText.setToolTip(this, tooltip(row, shown));
            return this;
        }

        /** @return whether the number is that of a method and not of the class of the row */
        boolean isOfMethod(int row) {
            return model().placingMethodAt(row) != null;
        }

        abstract @NotNull String text(@NotNull HotSpot shown, int row);

        @NotNull List<String> tooltip(int row, @NotNull HotSpot shown) {
            return List.of();
        }
    }
}
