package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.ide.TreeExpander;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.util.IconLoader;
import com.intellij.pom.Navigatable;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.TableSpeedSearch;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.export.MarkdownTable;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.frequency.FrequencyTexts;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotEntry;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.hotspots.ShortExplanation;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Severity;
import stau.metro.ui.LiteralText;
import stau.metro.ui.QuietColor;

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
import java.util.stream.Collectors;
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
 * The hot spots of the Summary, worst first, with the methods of a class folded under it and, when they are grouped by
 * package, the classes under their package and it under its module: opens them, shows them in their table, expands and
 * collapses the rows, keeps the sort. A press on the arrow of a row, Right and Left as in a tree, the menu, and Enter
 * and a double click on a package or a module expand and collapse; none of them opens the editor.
 */
final class HotSpotTable extends NavigatableTable {

    private static final int EXPLANATION_WIDTH = 420;
    private static final int SMELLS_WIDTH = 150;
    private static final int MAX_SMELLS_WIDTH = 260;
    // The cells have less padding than the headers: with this much more, the numbers end where their header does and do
    // not touch the text of the next column, which starts where its header does
    private static final int CELL_PADDING = 6;
    // The width down to which Element makes room for the other columns, and the most that the Explanation takes from it
    // to show its shortest texts whole
    private static final int LONG_TEXT_FLOOR = 150;
    // The width for the Explanation before the columns that repeat something of the row, and before any other: that of
    // its longest text, and that of its longest first value, up to this one
    private static final int MAX_EXPLANATION_FLOOR = 380;
    // Element keeps whole the names of the classes up to this width, which the Explanation gives
    private static final int MAX_NAME_FLOOR = 240;
    // The columns from left to right by default, those that the results have
    private static final int[] COLUMNS_IN_ORDER = {SEVERITY_COLUMN, ELEMENT_COLUMN, LEVEL_COLUMN, SMELLS_COLUMN,
            EXCESS_COLUMN, COMMITS_COLUMN, PRIORITY_COLUMN, COUNT_COLUMN, EXPLANATION_COLUMN, CHANGE_COLUMN};
    // The columns that go, from first to last, when the table is too narrow to show them all whole. The first ones
    // repeat what the row says: the name of an element its category, and the Explanation its metrics
    private static final int[] REPEATED = {LEVEL_COLUMN, COUNT_COLUMN};
    private static final int[] NEXT_TO_GO = {COMMITS_COLUMN, PRIORITY_COLUMN, SMELLS_COLUMN};
    // How many rows, the worst ones, give the width of the Explanation
    private static final int MEASURED_EXPLANATIONS = 500;

    private final BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate;
    private final BiPredicate<MetricLevel, String> showInTable;
    private final @Nullable AcceptanceActions acceptances;
    private final @Nullable BiConsumer<String, Crossing> explain;
    // What the menu of a hot spot offers of its metrics besides explaining them: Charts... and Evolution...
    private Function<HotSpot, List<AnAction>> metricItems = hotSpot -> List.of();
    // Show What Adds Up and Show Dependency Cycle, in the menu of a hot spot
    private Function<HotSpot, List<AnAction>> breakdownItems = hotSpot -> List.of();
    private Function<HotSpot, List<AnAction>> cycleItems = hotSpot -> List.of();
    // Copy as AI Prompt, in the same menu
    private Function<HotSpot, List<? extends AnAction>> promptItems = hotSpot -> List.of();
    // What the menu of a row offers of its element last: Exclude Package from Metrics
    private BiFunction<MetricLevel, String, List<? extends AnAction>> elementItems = (level, element) -> List.of();
    // The line that Copy as Markdown puts above the rows: the global line of the Summary
    private Supplier<@Nullable String> markdownHeading = () -> null;
    // The last press was on an arrow and the button is still down
    private boolean arrowPressed = false;
    private RowExpansion.Opening opening = RowExpansion.Opening.AS_LEFT;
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
    private ExplanationWidths explanationWidths = new ExplanationWidths(0, 0, 0, 0);
    // The font that the widths of the columns are for, null before the first rows
    private @Nullable Font widthsFont = null;
    // The width that the last change of font gave each column, by its number
    private final Map<Integer, FollowedWidth> followedWidths = new HashMap<>();

    /**
     * The widths of the Explanation that show it better or worse, worked out when the rows change
     *
     * @param whole      that shows its texts whole, or as much of them as MAX_EXPLANATION_FLOOR lets
     * @param firstValue that shows the first value of every row, with its limit and its metric in words, with the same
     *                   maximum
     * @param cut        that shows the shortest text of every row and that there is more, up to LONG_TEXT_FLOOR. With
     *                   less, no row says that there is more: it would be there only for those with short numbers
     * @param shortest   that shows the shortest text of every row, up to the same width
     */
    private record ExplanationWidths(int whole, int firstValue, int cut, int shortest) {
    }

    /**
     * The width that a change of font gave a column
     *
     * @param inProportion the one it had, made larger or smaller as the font was
     * @param width        the one it got, rounded and with what its texts needed besides
     * @param whole        whether it has to show its texts whole: with this font, one that cut them may show them whole
     */
    private record FollowedWidth(float inProportion, int width, boolean whole) {
    }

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
        TableSpeedSearch.installOn(this, (value, cell) -> speedSearchText(value, cell.row, cell.column));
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
                if (row >= 0 && isFoldingSection(row)) {
                    toggle(row);
                } else if (row >= 0) {
                    open(row, true);   // a single click is autoscroll's (ResultsAutoscroll)
                }
            }
        });
        new ResultsAutoscroll().install(this);
        // As in a tree: Right expands a collapsed row or goes into an expanded one, and Left collapses an expanded row
        // or goes to the one it is inside of; otherwise they do what the table did
        final KeyStroke right = KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0);
        final ActionListener tableRight = getActionForKeyStroke(right);
        registerKeyboardAction(event -> right(event, tableRight), right, WHEN_FOCUSED);
        final KeyStroke left = KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0);
        final ActionListener tableLeft = getActionForKeyStroke(left);
        registerKeyboardAction(event -> left(event, tableLeft), left, WHEN_FOCUSED);
        final KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
        final ActionListener tableEnter = getActionForKeyStroke(enter);
        registerKeyboardAction(event -> {
            if (getSelectedRow() >= 0 && isFoldingSection(getSelectedRow())) {
                toggle(getSelectedRow());
            } else {
                tableEnter.actionPerformed(event);
            }
        }, enter, WHEN_FOCUSED);
    }

    // A package or a module with its hot spots: what is wanted of it is to see them or to fold them
    private boolean isFoldingSection(int row) {
        return model().isSection(row) && model().isExpandable(row);
    }

    // Going through the rows would leave the results for the Project view at every package
    @Override
    protected boolean followsSelection(int viewRow) {
        return !model().isSection(viewRow);
    }

    // Expand All and Collapse All of the IDE, with their shortcuts
    @Override
    protected @Nullable TreeExpander treeExpander() {
        return getModel() instanceof HotSpotTableModel model && model.isNested() ? new RowExpander() : null;
    }

    private final class RowExpander implements TreeExpander {

        @Override
        public void expandAll() {
            changeRows(() -> model().expandAll());
        }

        @Override
        public boolean canExpand() {
            return model().canSetAllExpanded(true);
        }

        @Override
        public void collapseAll() {
            changeRows(() -> model().collapseAll());
        }

        @Override
        public boolean canCollapse() {
            return model().canSetAllExpanded(false);
        }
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
    void show(@NotNull List<? extends HotSpotEntry> entries, boolean snapshot) {
        show(entries, snapshot, HotSpotTableModel.hasSmells(entries), ChangeFrequency.NONE);
    }

    /** @param opening which rows open, besides those the user did, from the next ones shown on */
    void setOpening(@NotNull RowExpansion.Opening opening) {
        this.opening = opening;
    }

    /**
     * Replaces the rows. The Change column appears only with a snapshot, Commits and Priority only with commits
     * counted, and Smells only with some design smell. While the columns stay the same the model is reused; otherwise
     * the new model takes the expanded classes of the previous one and is sorted by the keys the user chose, up to the
     * first one whose column does not exist. Either way the columns that stay keep their width and their order. The
     * selected element is selected again when it is still there, or the row it is folded in.
     *
     * @param smells whether some hot spot of the report has a design smell, also when none of these entries does, as
     *               with a level chosen
     */
    void show(@NotNull List<? extends HotSpotEntry> entries, boolean snapshot, boolean smells,
              @NotNull ChangeFrequency frequency) {
        changeRows(() -> replaceRows(entries, snapshot, smells, frequency), false);
    }

    /**
     * The commits of the hot spots shown, which are counted after they are shown: as {@link #show}, and the selected
     * row stays in view when it was, as another sort would move it.
     */
    void showFrequency(@NotNull List<? extends HotSpotEntry> entries, boolean snapshot, boolean smells,
                       @NotNull ChangeFrequency frequency) {
        changeRows(() -> replaceRows(entries, snapshot, smells, frequency));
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
                addColumn(new HideableColumn(column));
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
     * Runs a change of the rows and selects again the element that was selected, or the row it is folded in. When the
     * selected row was in view, in a viewport that shows the table, it is scrolled to again. Autoscroll does not follow
     * that selection.
     */
    private void changeRows(@NotNull Runnable change) {
        changeRows(change, true);
    }

    // A refresh does not scroll here: the Summary keeps the position of the view and scrolls to the selection itself
    private void changeRows(@NotNull Runnable change, boolean keepInView) {
        final boolean wasInView = keepInView && isSelectionInView();
        restoreSelection(() -> {
            final int selectedRow = getSelectedRow();
            final HotSpotTableModel.RowId selected = selectedRow >= 0 && getModel() instanceof HotSpotTableModel model
                    ? model.idAt(selectedRow) : null;
            change.run();
            if (selected != null && getModel() instanceof HotSpotTableModel model) {
                final int row = model.rowOf(selected);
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

    private void replaceRows(@NotNull List<? extends HotSpotEntry> entries, boolean snapshot, boolean smells,
                             @NotNull ChangeFrequency frequency) {
        followLook();   // the columns that come have the widths for the font of now, as those that stay must
        final HotSpotTableModel previous = getModel() instanceof HotSpotTableModel model ? model : null;
        final RowExpansion expansion = previous == null ? new RowExpansion(Set.of()) : previous.expansion();
        expansion.setOpening(opening);
        if (previous != null && previous.hasColumnsOf(snapshot, smells, frequency)) {
            previous.setGroups(entries, frequency);
            fitToContents(previous);
        } else {
            final HotSpotTableModel model =
                    new HotSpotTableModel(entries, snapshot, smells, frequency, expansion);
            model.sort(chosenSort.stream().takeWhile(key -> model.hasColumn(key.getColumn())).toList());
            followedWidths.clear();
            fitToContents(model);   // before its columns are made
            setModel(model);
        }
        // in the language of the plugin, which may have changed
        getColumnModel().getColumns().asIterator().forEachRemaining(
                column -> column.setHeaderValue(getModel().getColumnName(column.getModelIndex())));
        getTableHeader().repaint();
    }

    /**
     * The font of the table may have changed, as with a zoom of the IDE. Every column keeps its size next to its texts,
     * also one that the user gave its width, and those that showed their texts whole go on doing so. With the font of
     * before, as after a zoom and back, the columns have the widths of before. With the same font, as after a change of
     * theme, every column stays as it is.
     */
    void followLook() {
        final Font before = widthsFont;
        final Font font = getFont();
        if (font.equals(before)) {
            return;
        }
        widthsFont = font;
        if (before == null || !(getModel() instanceof HotSpotTableModel model)) {
            return;
        }
        final float ratio = font.getSize2D() / before.getSize2D();
        final List<HideableColumn> whole = columnsToKeepWhole();
        final Map<Integer, Float> inProportion = new HashMap<>();
        for (HideableColumn column : columns()) {
            if (column.getModelIndex() == SEVERITY_COLUMN) {
                sizeSeverityColumn();
            } else {
                final float width = widthInProportion(column) * ratio;
                inProportion.put(column.getModelIndex(), width);
                column.setPreferredWidth(Math.round(width));
            }
        }
        measureContents(model);
        growToContents(whole);
        followedWidths.clear();
        for (HideableColumn column : columns()) {
            final Float width = inProportion.get(column.getModelIndex());
            if (width != null) {
                followedWidths.put(column.getModelIndex(),
                        new FollowedWidth(width, column.widthWhenShown(), whole.contains(column)));
            }
        }
        revalidate();
    }

    // The width of the column without what the last change of font added to it: the rounding, and what its texts needed,
    // as their width does not grow in proportion to the font. Its width of now if it has had another one since then
    private float widthInProportion(@NotNull HideableColumn column) {
        final FollowedWidth followed = followedWidth(column);
        return followed == null ? column.widthWhenShown() : followed.inProportion();
    }

    // What the last change of font gave the column, null if it has had another width since then
    private @Nullable FollowedWidth followedWidth(@NotNull HideableColumn column) {
        final FollowedWidth followed = followedWidths.get(column.getModelIndex());
        return followed != null && followed.width() == column.widthWhenShown() ? followed : null;
    }

    // The texts of other rows may be longer: the columns that showed whole those of the rows before show these too
    private void fitToContents(@NotNull HotSpotTableModel model) {
        final List<HideableColumn> whole = wholeColumns();
        measureContents(model);
        growToContents(whole);
        // with other texts, a column that cut those of before may have room for all of these
        final Set<Integer> wholeNow = wholeColumns().stream().map(TableColumn::getModelIndex)
                .collect(Collectors.toSet());
        followedWidths.replaceAll((number, followed) -> new FollowedWidth(
                followed.inProportion(), followed.width(), followed.whole() || wholeNow.contains(number)));
    }

    // Those that showed their texts whole before the font changed, the last time and also now
    private List<HideableColumn> columnsToKeepWhole() {
        return wholeColumns().stream().filter(column -> {
            final FollowedWidth followed = followedWidth(column);
            return followed == null || followed.whole();
        }).toList();
    }

    // Excess and Smells, when they have the width that their texts ask for: not when the user gave them one, nor when a
    // column that the user made wider took it from them
    private List<HideableColumn> wholeColumns() {
        return columns().stream()
                .filter(column -> column.getModelIndex() == EXCESS_COLUMN || column.getModelIndex() == SMELLS_COLUMN)
                .filter(column -> !column.isWidthChosen()
                        && column.widthWhenShown() >= contentWidth(column.getModelIndex()))
                .toList();
    }

    private void growToContents(@NotNull List<HideableColumn> columns) {
        columns.forEach(column -> column.setPreferredWidth(
                Math.max(column.widthWhenShown(), contentWidth(column.getModelIndex()))));
    }

    // The width that Excess and Smells take for their longest text
    private int contentWidth(int number) {
        final int longest = contentWidths.getOrDefault(number, 0);
        return number == SMELLS_COLUMN ? Math.min(JBUI.scale(MAX_SMELLS_WIDTH), longest) : longest;
    }

    // The longest texts of Excess, of Smells and of Element, among those of the rows but the methods inside a class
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
        final int gap = new JLabel().getIconTextGap();
        final int longestName = IntStream.range(0, model.getRowCount()).filter(row -> !model.isChild(row))
                .map(row -> metrics.stringWidth(LeftEllipsis.shortest(model.shownName(row)))
                        + model.depthAt(row) * (arrowWidth() + gap)
                        + (model.isSection(row) ? gap + sectionIcon(model.levelAt(row)).getIconWidth() : 0))
                .max().orElse(0);
        final int arrow = model.isNested() ? arrowWidth() + gap : 0;
        contentWidths.put(ELEMENT_COLUMN,
                longestName + arrow + JBUI.scale(2 * CELL_PADDING) + getColumnModel().getColumnMargin());
        measureExplanations(model, metrics);
    }

    private void measureExplanations(@NotNull HotSpotTableModel model, @NotNull FontMetrics metrics) {
        final List<ShortExplanation> explanations = IntStream.range(0, model.getRowCount())
                .filter(row -> !model.isChild(row)).limit(MEASURED_EXPLANATIONS)
                .mapToObj(model::shortExplanationAt).toList();
        final int most = JBUI.scale(MAX_EXPLANATION_FLOOR);
        explanationWidths = new ExplanationWidths(
                Math.min(most, widest(explanations, ShortExplanation::whole, metrics) + JBUI.scale(CELL_PADDING)),
                Math.min(most,
                        widest(explanations, ShortExplanation::upToFirstValue, metrics) + JBUI.scale(CELL_PADDING)),
                Math.min(JBUI.scale(LONG_TEXT_FLOOR), widest(explanations, ShortExplanation::shortestCut, metrics)),
                Math.min(JBUI.scale(LONG_TEXT_FLOOR),
                        widest(explanations, explanation -> explanation.shortest().text(), metrics)));
    }

    // The width of a cell for the longest of those texts, with nothing to spare
    private int widest(@NotNull List<ShortExplanation> explanations, @NotNull Function<ShortExplanation, String> text,
                       @NotNull FontMetrics metrics) {
        final Insets insets = new DefaultTableCellRenderer().getTableCellRendererComponent(this, "", false, false, -1,
                -1) instanceof JComponent cell ? cell.getInsets() : JBUI.emptyInsets();
        return explanations.stream().map(text).mapToInt(metrics::stringWidth).max().orElse(0)
                + insets.left + insets.right + JBUI.scale(CELL_PADDING) + getColumnModel().getColumnMargin();
    }

    // A press on the arrow of a row expands or collapses it: the table neither selects the row nor opens it, also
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

    /** @return the arrow of a row with others inside, in the coordinates of the table; null for any other row */
    @Nullable Rectangle arrowBounds(int viewRow) {
        final int column = convertColumnIndexToView(ELEMENT_COLUMN);
        if (column < 0 || viewRow < 0 || viewRow >= getRowCount() || !model().isExpandable(viewRow)) {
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
        if (row >= 0 && model().isExpanded(row)) {
            select(row + 1);
        } else if (row >= 0 && model().isExpandable(row)) {
            toggle(row);
        } else if (tableAction != null) {
            tableAction.actionPerformed(event);
        }
    }

    private void left(@NotNull ActionEvent event, @Nullable ActionListener tableAction) {
        final int row = getSelectedRow();
        if (row >= 0 && model().isExpanded(row)) {
            toggle(row);
        } else if (row >= 0 && model().parentRow(row) >= 0) {
            select(model().parentRow(row));
        } else if (tableAction != null) {
            tableAction.actionPerformed(event);
        }
    }

    // The user's selection, which autoscroll follows
    private void select(int row) {
        setRowSelectionInterval(row, row);
        scrollRectToVisible(getCellRect(row, 0, true));
    }

    /**
     * Selects the hot spot after the selected row, or before it, in the order of the rows with every row expanded,
     * going round at the ends. With no row selected, as when the hot spot selected last was accepted and left the
     * rows, it goes on from the position of the hot spot selected last, where the one after it now is; without one,
     * from the first hot spot or the last one. The rows it is inside of are expanded to show it. It is scrolled into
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
            // a context row stands right before the first hot spot inside it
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
            select(model.reveal(target));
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
                warn(point, MetroBundle.message("charts.navigate.missing"));
            }
        }));
        final HotSpot hotSpot = hotSpotAt(viewRow);
        menu.addSeparator();
        if (hotSpot != null) {
            menu.addAll(metricItems.apply(hotSpot));
            menu.addAll(breakdownItems.apply(hotSpot));
            menu.addAll(cycleItems.apply(hotSpot));
        }
        if (explain != null && hotSpot != null) {
            addExplanations(menu, (String) model().getValueAt(viewRow, ELEMENT_COLUMN), hotSpot.crossings());
        }
        menu.addSeparator();
        menu.add(CopyAction.create(this));
        menu.add(CopyAsMarkdownAction.selection(this));
        menu.add(CopyAsMarkdownAction.all(this));
        if (hotSpot != null) {
            menu.addAll(promptItems.apply(hotSpot));
        }
        if (acceptances != null && acceptances.isAvailable()) {
            menu.addSeparator();
            menu.addAll(acceptanceItems(acceptances, viewRow));
        }
        menu.addAll(elementItems.apply(level, element));
        if (model().isNested()) {
            menu.addSeparator();
            menu.add(withShortcutOf(IdeActions.ACTION_EXPAND_ALL, DumbAwareAction.create(
                    MetroBundle.message("expand.all"), event -> changeRows(() -> model().expandAll()))));
            menu.add(withShortcutOf(IdeActions.ACTION_COLLAPSE_ALL, DumbAwareAction.create(
                    MetroBundle.message("collapse.all"), event -> changeRows(() -> model().collapseAll()))));
        }
        return menu;
    }

    /** An item of the menu of a row that is a link above the rows too, while the row is the selected one. */
    record RowLink(@NotNull @Nls String text, @NotNull AnAction action) {
    }

    /** How many links a row has at most: see {@link #linksOf} */
    static final int MAX_LINKS = 5;

    /**
     * The items of the menu of a row that are used most, in the order in which they matter: what adds up to its values,
     * its dependency cycle, how they went in the last runs, accepting them and copying a prompt for an AI assistant.
     */
    @NotNull List<RowLink> linksOf(int viewRow) {
        final HotSpot hotSpot = hotSpotAt(viewRow);
        final List<RowLink> links = new ArrayList<>(MAX_LINKS);
        if (hotSpot != null) {
            addLink(links, MetroBundle.message("summary.selection.breakdown"), breakdownItems.apply(hotSpot));
            addLink(links, MetroBundle.message("summary.selection.cycle"), cycleItems.apply(hotSpot));
            addLink(links, MetroBundle.message("evolution.action"), metricItems.apply(hotSpot).stream()
                    .filter(ShowEvolutionAction.class::isInstance).toList());
        }
        if (acceptances != null && acceptances.isAvailable()) {
            final List<AnAction> items = acceptanceItems(acceptances, viewRow);
            addLink(links, items.isEmpty() ? "" : items.getFirst().getTemplatePresentation().getText(), items);
        }
        if (hotSpot != null) {
            addLink(links, MetroBundle.message("ai.copy.action"), promptItems.apply(hotSpot));
        }
        return links;
    }

    private static void addLink(@NotNull List<RowLink> links, @NotNull @Nls String text,
                                @NotNull List<? extends AnAction> items) {
        if (!items.isEmpty()) {
            links.add(new RowLink(text, items.getFirst()));
        }
    }

    private static @NotNull AnAction withShortcutOf(@NonNls @NotNull String id, @NotNull AnAction action) {
        final AnAction registered = ActionManager.getInstance().getAction(id);
        if (registered != null) {
            action.copyShortcutFrom(registered);
        }
        return action;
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
    // names it ("Explain Cyclomatic Complexity"); of several, the items of a submenu, each with the name of its metric
    private void addExplanations(@NotNull DefaultActionGroup menu, @NotNull String element,
                                 @NotNull List<Crossing> crossings) {
        if (crossings.size() == 1) {
            final Crossing crossing = crossings.get(0);
            menu.add(new ExplainAction(MetroBundle.message("ui.explanation.open-action.metric",
                    crossing.metric().getDisplayName()), element, crossing));
            return;
        }
        final DefaultActionGroup metrics = new DefaultActionGroup();
        metrics.setPopup(true);
        metrics.getTemplatePresentation().setText(MetroBundle.message("ui.explanation.open-action"));
        for (Crossing crossing : crossings) {
            metrics.add(new ExplainAction(crossing.metric().getDisplayName(), element, crossing));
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

    // An Explanation is found by the abbreviations of its metrics too, which are the headers of the other tables
    private @NotNull String speedSearchText(@Nullable Object value, int viewRow, int viewColumn) {
        final String text = value == null ? "" : value.toString();
        return convertColumnIndexToModel(viewColumn) == EXPLANATION_COLUMN
                ? text + ' ' + model().explanationAt(viewRow).abbreviated() : text;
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

    /** @param items gives the item of the menu of a hot spot that shows what its values come from */
    void setBreakdownItems(@NotNull Function<HotSpot, List<AnAction>> items) {
        breakdownItems = items;
    }

    /** @param items gives the item of the menu of a hot spot that shows its dependency cycle */
    void setCycleItems(@NotNull Function<HotSpot, List<AnAction>> items) {
        cycleItems = items;
    }

    /** @param items gives the item of the menu of a hot spot that copies a prompt for an AI assistant */
    void setPromptItems(@NotNull Function<HotSpot, List<? extends AnAction>> items) {
        promptItems = items;
    }

    void setElementItems(@NotNull BiFunction<MetricLevel, String, List<? extends AnAction>> items) {
        elementItems = items;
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
     * the rows the table would show with every row expanded, so the methods of a collapsed class too, under their
     * class, in the order of the table ({@link HotSpotTableModel#hotSpotsInOrder}); the visible columns in their
     * order. The rows the table has expanded stay as they are.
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

    @Override
    protected @Nullable @Nls String whyNotOpened(int viewRow) {
        return missingCode(model().levelAt(viewRow), true);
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
    private HideableColumn column(int number) {
        return (HideableColumn) getColumnModel().getColumn(convertColumnIndexToView(number));
    }

    // The header, the width and the renderer of a column that comes
    private void configure(int number) {
        column(number).setHeaderRenderer(headerRenderer);
        switch (number) {
            case SEVERITY_COLUMN -> configureSeverityColumn();
            case ELEMENT_COLUMN -> configureElementColumn();
            case LEVEL_COLUMN -> {
                column(LEVEL_COLUMN).setPreferredWidth(JBUI.scale(95));
                column(LEVEL_COLUMN).setCellRenderer(new TextCellRenderer());
            }
            case SMELLS_COLUMN -> configureSmellsColumn();
            case EXCESS_COLUMN -> configureExcessColumn();
            case COMMITS_COLUMN -> configureCommitsColumn();
            case PRIORITY_COLUMN -> configurePriorityColumn();
            case COUNT_COLUMN -> configureCountColumn();
            case EXPLANATION_COLUMN -> configureExplanationColumn();
            default -> column(number).setCellRenderer(new TextCellRenderer());   // Change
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
     * while Element and Explanation still have width to give. Here a column keeps the width of its header, Excess and
     * Smells that of their cells, and the Explanation one that says what is wrong and beyond which limit, unless the
     * user made it narrower. When not even that fits, whole columns go ({@link #hideWhatDoesNotFit}), as a number cut
     * reads as another one, until there is room for them again; what is left makes room as {@link #takeWhatDoesNotFit}
     * says.
     */
    @Override
    public void doLayout() {
        if (!(getModel() instanceof HotSpotTableModel)) {
            super.doLayout();
            return;
        }
        if (getTableHeader().getResizingColumn() != null) {
            super.doLayout();
            // the widths that the user sees are the ones to keep: a table would keep them scaled to what it prefers
            shownColumns().forEach(column -> column.setPreferredWidth(column.getWidth()));
            ((HideableColumn) getTableHeader().getResizingColumn()).setWidthChosen();
            return;
        }
        hideWhatDoesNotFit();
        final List<HideableColumn> columns = shownColumns();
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

    private List<HideableColumn> shownColumns() {
        return columns().stream().filter(column -> !column.isHidden()).toList();
    }

    // Those that the rows have, shown or not
    private List<HideableColumn> columns() {
        return Collections.list(getColumnModel().getColumns()).stream().map(HideableColumn.class::cast).toList();
    }

    // Leaves without width the first columns to go, as many as it takes for the others to have what they need, and
    // gives it back to those that fit again. Those that repeat something go as soon as the Explanation is cut, and the
    // next ones only when its first value would be. The Explanation is the last one, when Element has made room too
    private void hideWhatDoesNotFit() {
        final HideableColumn explanation = column(EXPLANATION_COLUMN);
        final int wanted = floorOf(explanation);
        final int least = leastOf(explanation);
        final int firstValue = Math.max(least, Math.min(wanted, explanationWidths.firstValue()));
        int missing = Collections.list(getColumnModel().getColumns()).stream().mapToInt(this::floorOf).sum()
                - getWidth();
        missing = hide(REPEATED, missing);
        missing = hide(NEXT_TO_GO, missing - (wanted - firstValue));
        final int roomInExplanation = firstValue - least;
        final int roomInElement = Math.max(0, floorOf(column(ELEMENT_COLUMN)) - JBUI.scale(LONG_TEXT_FLOOR));
        explanation.setHidden(missing > roomInExplanation + roomInElement && getWidth() > 0);
    }

    // Hides columns while something is missing, and returns what still is
    private int hide(int @NotNull [] numbers, int missing) {
        int left = missing;
        for (int number : numbers) {
            if (convertColumnIndexToView(number) >= 0) {
                column(number).setHidden(left > 0 && getWidth() > 0);
                left -= column(number).isHidden() ? floorOf(column(number)) : 0;
            }
        }
        return left;
    }

    // The least that the Explanation needs: its header and its shortest texts
    private int leastOf(@NotNull HideableColumn explanation) {
        return Math.min(floorOf(explanation), Math.max(headerWidth(explanation), explanationWidths.shortest()));
    }

    // Takes from the floors what the table has no room for: first from the Explanation, down to its shortest texts, and
    // then from Element, down to a third of the table. Only in a table with less room than that, from the others
    private void takeWhatDoesNotFit(@NotNull List<HideableColumn> columns, int @NotNull [] floors) {
        final int missing = IntStream.of(floors).sum() - getWidth();
        if (missing <= 0) {
            return;
        }
        final List<Integer> numbers = columns.stream().map(TableColumn::getModelIndex).toList();
        final int explanation = numbers.indexOf(EXPLANATION_COLUMN);
        if (explanation >= 0) {
            floors[explanation] = Math.max(leastOf(columns.get(explanation)), floors[explanation] - missing);
        }
        final int icon = numbers.indexOf(SEVERITY_COLUMN);
        final int element = numbers.indexOf(ELEMENT_COLUMN);
        final int width = getWidth() - floors[icon];
        final int others = IntStream.of(floors).sum() - floors[icon] - floors[element];
        floors[element] = Math.min(floors[element], Math.max(width / 3, width - others));
        final double share = Math.min(1, (width - floors[element]) / (double) Math.max(1, others));
        for (int i = 0; i < floors.length; i++) {
            if (i != icon && i != element) {
                floors[i] = (int) (floors[i] * share);
            }
        }
    }

    // The width that a column needs, whether it is shown or not
    private int floorOf(@NotNull TableColumn column) {
        final int preferred = ((HideableColumn) column).widthWhenShown();
        return Math.min(preferred, switch (column.getModelIndex()) {
            case SEVERITY_COLUMN -> preferred;   // its icon
            case ELEMENT_COLUMN -> Math.max(Math.max(JBUI.scale(LONG_TEXT_FLOOR), headerWidth(column)),
                    Math.min(JBUI.scale(MAX_NAME_FLOOR), contentWidths.getOrDefault(ELEMENT_COLUMN, 0)));
            case EXPLANATION_COLUMN -> Math.max(headerWidth(column), explanationWidths.whole());
            default -> Math.max(headerWidth(column), contentWidths.getOrDefault(column.getModelIndex(), 0));
        });
    }

    @Override
    protected @NotNull JTableHeader createDefaultTableHeader() {
        return new Header();
    }

    /**
     * The edge between two columns with hidden ones in it is that of the column before them: the hidden ones have no
     * width that a drag could change.
     */
    private final class Header extends JBTableHeader {

        // How near an edge the look and feel starts a drag of it
        private static final int EDGE = 3;

        @Override
        public int columnAtPoint(Point point) {
            final int column = super.columnAtPoint(point);
            final int before = column < 0 ? -1 : lastShownBefore(column);
            return before >= 0 && before < column - 1 && point.x - getHeaderRect(column).x <= EDGE ? before : column;
        }

        private int lastShownBefore(int column) {
            int before = column - 1;
            while (before >= 0 && getColumnModel().getColumn(before).getWidth() == 0) {
                before--;
            }
            return before;
        }
    }

    // The header of a column as the look and feel paints it, over its numbers when it has them, with a tooltip that says
    // what the column is
    private final class ExplainedHeader implements TableCellRenderer {

        // Element and, in gray, that the rows are worst first: the label of the look and feel has only one color
        private final SimpleColoredComponent worstFirst = new SimpleColoredComponent();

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
                    return worstFirst(label);
                }
                label.setHorizontalAlignment(column >= 0 && isNumberColumn(column)
                        ? SwingConstants.RIGHT : SwingConstants.LEFT);
            }
            return header;
        }

        // As the label of the look and feel, with its tooltip
        private Component worstFirst(JLabel label) {
            worstFirst.clear();
            worstFirst.setOpaque(false);
            worstFirst.setFont(label.getFont());
            worstFirst.setForeground(label.getForeground());
            worstFirst.setBorder(null);
            worstFirst.setMyBorder(null);
            worstFirst.setIpad(label.getInsets());
            worstFirst.setToolTipText(label.getToolTipText());
            HeaderRenderer.appendWorstFirst(worstFirst, label.getText());
            return worstFirst;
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

    private void sizeSeverityColumn() {
        column(SEVERITY_COLUMN).setMaxWidth(JBUI.scale(28));   // the width it prefers is never above it
        column(SEVERITY_COLUMN).setPreferredWidth(JBUI.scale(24));
    }

    private void configureSeverityColumn() {
        sizeSeverityColumn();
        column(SEVERITY_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, null, isSelected, hasFocus, row, column);
                final HotSpot shown = model().shownAt(row);
                final HotSpot own = hotSpotAt(row);
                // The one of a method, or of what a package has inside, only when it is worse than that of the row
                final boolean ofMethod = own == null || shown.severity().compareTo(own.severity()) > 0;
                final HotSpot hotSpot = ofMethod ? shown : own;
                final String severity = HotSpotTexts.severity(hotSpot);
                final String text = !ofMethod ? severity
                        : model().isSection(row) ? HotSpotTexts.ofInside(severity, model().nameInside(row, shown))
                        : HotSpotTexts.ofMethod(severity, model().nameInside(row, shown));
                // Whole also when it is that of a method, as a faint one is hard to see: its tooltip and the gray Excess
                // say whose it is
                setIcon(severityIcon(hotSpot));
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

    private void configureElementColumn() {
        column(ELEMENT_COLUMN).setPreferredWidth(JBUI.scale(320));
        column(ELEMENT_COLUMN).setCellRenderer(new DefaultTableCellRenderer() {
            // A long name is cut at the start, with the whole name in the tooltip and the accessible name. What is
            // inside another row is one level further in; a row with others inside has an arrow
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                final HotSpotTableModel model = model();
                final String whole = value == null ? "" : value.toString();
                final boolean expanded = model.isExpanded(row);
                Icon icon = null;
                if (model.isNested()) {
                    icon = !model.isExpandable(row) ? EmptyIcon.create(arrowWidth(), arrowHeight())
                            : expanded ? UIUtil.getTreeExpandedIcon() : UIUtil.getTreeCollapsedIcon();
                }
                if (model.isSection(row)) {
                    icon = new IconPair(icon, sectionIcon(model.levelAt(row)), getIconTextGap());
                }
                if (model.depthAt(row) > 0) {
                    setBorder(BorderFactory.createCompoundBorder(getBorder(),
                            new EmptyBorder(0, model.depthAt(row) * (arrowWidth() + getIconTextGap()), 0, 0)));
                }
                setIcon(icon);
                final Insets insets = getInsets();
                final int iconWidth = icon == null ? 0 : icon.getIconWidth() + getIconTextGap();
                final int width = MetricCellRenderer.cellWidth(table, column) - insets.left - insets.right - iconWidth;
                final String shown = LeftEllipsis.fit(model.shownName(row), width,
                        getFontMetrics(getFont())::stringWidth);
                setText(shown);
                LiteralText.setToolTip(this, shown.equals(whole) ? null : whole);
                final HotSpotEntry entry = model.entryAt(row);
                getAccessibleContext().setAccessibleName(entry != null && model.isExpandable(row)
                        ? HotSpotTexts.groupName(whole, expanded, entry) : whole);
                return this;
            }
        });
    }

    private static @NotNull Icon sectionIcon(@NotNull MetricLevel level) {
        return level == MetricLevel.MODULE ? AllIcons.Nodes.Module : AllIcons.Nodes.Package;
    }

    /** The arrow of a row, if the rows have one, and the icon of what it is */
    private record IconPair(@Nullable Icon arrow, @NotNull Icon icon, int gap) implements Icon {

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            if (arrow != null) {
                arrow.paintIcon(component, graphics, x, y + (getIconHeight() - arrow.getIconHeight()) / 2);
            }
            icon.paintIcon(component, graphics, x + getIconWidth() - icon.getIconWidth(),
                    y + (getIconHeight() - icon.getIconHeight()) / 2);
        }

        @Override
        public int getIconWidth() {
            return icon.getIconWidth() + (arrow == null ? 0 : arrow.getIconWidth() + gap);
        }

        @Override
        public int getIconHeight() {
            return Math.max(icon.getIconHeight(), arrow == null ? 0 : arrow.getIconHeight());
        }
    }

    private void configureExcessColumn() {
        column(EXCESS_COLUMN).setPreferredWidth(
                Math.max(JBUI.scale(80), contentWidth(EXCESS_COLUMN)));
        // The excess of the worst metric, with the crossing that gives it in the tooltip
        column(EXCESS_COLUMN).setCellRenderer(new NumberCellRenderer() {
            @Override
            @NotNull String text(@NotNull HotSpot shown, int row) {
                return HotSpotTexts.excess(shown.mostExceeded());
            }

            @Override
            @NotNull List<String> tooltip(int row, @NotNull HotSpot shown) {
                return ownThenMethod(row, hotSpot -> HotSpotTexts.namedCrossing(hotSpot.mostExceeded()));
            }
        });
    }

    // What says where a number of the row comes from and, when the row shows that of a method, or of something inside a
    // package, what says it of that one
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
            final String name = model().nameInside(row, method);
            lines.add(model().isSection(row) ? HotSpotTexts.ofWorstInside(name, ofMethod)
                    : HotSpotTexts.ofWorstMethod(name, ofMethod));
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
        column(EXPLANATION_COLUMN).setCellRenderer(new TextCellRenderer() {
            // The cell has the whole parts of the Explanation that fit (ShortExplanation), and the tooltip a line for each
            // metric, by its full name. In gray, as in Excess, the value of a method without room to say that it is one
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                setForeground(null);   // the renderer is reused: the color of the previous row goes
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                final Insets insets = getInsets();
                final int room = MetricCellRenderer.cellWidth(table, column) - insets.left - insets.right;
                final ShortExplanation explanation = model().shortExplanationAt(row);
                final ShortExplanation.Shown shown =
                        table.getColumnModel().getColumn(column).getWidth() < explanationWidths.cut()
                                ? explanation.shortest()
                                : explanation.fit(room, getFontMetrics(getFont())::stringWidth);
                setText(shown.text());
                if (shown.ofMethod() && !isSelected) {
                    super.setForeground(grayOf(this));
                }
                getAccessibleContext().setAccessibleName(explanationInFull(row));
                return this;
            }

            @Override
            @NotNull List<String> tooltip(int row) {
                final List<String> lines = new ArrayList<>(model().explanationLinesAt(row));
                final HotSpot method = model().explainingMethodAt(row);
                if (method != null) {
                    lines.addFirst(HotSpotTexts.inMethod(model().nameInside(row, method),
                            HotSpotTexts.namedCrossing(method.mostExceeded())));
                }
                return lines;
            }
        });
    }

    // What a screen reader says of the Explanation: the text that is copied and, before it, the value of the method that
    // the cell starts with
    private @NotNull String explanationInFull(int row) {
        final String text = model().explanationAt(row).text();
        final HotSpot method = model().explainingMethodAt(row);
        return method == null ? text : MetroBundle.message("summary.joined", HotSpotTexts.inMethod(
                model().nameInside(row, method), HotSpotTexts.crossing(method.mostExceeded())), text);
    }

    // The color of what is of a method in the row of its class
    private static @NotNull Color grayOf(@NotNull Component cell) {
        return QuietColor.of(cell.getBackground(), cell.getForeground());
    }

    // The names of the smells, with the values that show each one in the tooltip, a line for each
    private void configureSmellsColumn() {
        column(SMELLS_COLUMN).setPreferredWidth(Math.max(JBUI.scale(SMELLS_WIDTH), contentWidth(SMELLS_COLUMN)));
        column(SMELLS_COLUMN).setCellRenderer(new TextCellRenderer() {
            @Override
            @NotNull List<String> tooltip(int row) {
                return model().smellExplanationsAt(row);
            }
        });
    }

    // The tooltip says what the number is: the commits are those of the file, not of the element
    private void configureCommitsColumn() {
        column(COMMITS_COLUMN).setPreferredWidth(JBUI.scale(92));
        column(COMMITS_COLUMN).setCellRenderer(new NumberCellRenderer() {
            @Override
            @NotNull String text(@NotNull HotSpot shown, int row) {
                return FrequencyTexts.commits(commits(shown, row));
            }

            // A package has many files, and those of one of them would not say anything of it
            private @Nullable Integer commits(@NotNull HotSpot shown, int row) {
                final HotSpot ofRow = model().isSection(row) ? hotSpotAt(row) : shown;
                return ofRow == null ? null : model().frequency().commitsOf(ofRow);
            }

            @Override
            boolean isOfMethod(int row) {
                return hotSpotAt(row) == null;   // the file of a class is that of its methods
            }

            @Override
            @NotNull List<String> tooltip(int row, @NotNull HotSpot shown) {
                final String meaning = commits(shown, row) == null ? null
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

    /** A text that starts where that of its header does */
    private static class TextCellRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setBorder(BorderFactory.createCompoundBorder(getBorder(), JBUI.Borders.emptyLeft(CELL_PADDING)));
            LiteralText.setToolTip(this, tooltip(row));
            return this;
        }

        @NotNull List<String> tooltip(int row) {
            return List.of();
        }
    }

    /**
     * A number of the hot spot that gives the row its place ({@link HotSpotTableModel#shownAt}), to the right, where its
     * header ends. In gray when it is that of a method, as the row is of its class, or of what a package has inside: Copy
     * leaves it out.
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
                super.setForeground(grayOf(this));
            }
            LiteralText.setToolTip(this, tooltip(row, shown));
            return this;
        }

        /** @return whether the number is that of a method, or of something inside a package, and not of the row */
        boolean isOfMethod(int row) {
            return model().placingMethodAt(row) != null;
        }

        abstract @NotNull String text(@NotNull HotSpot shown, int row);

        @NotNull List<String> tooltip(int row, @NotNull HotSpot shown) {
            return List.of();
        }
    }
}
