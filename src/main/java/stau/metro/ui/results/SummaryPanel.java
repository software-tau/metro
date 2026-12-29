package stau.metro.ui.results;

import com.intellij.ide.OccurenceNavigator;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.wm.IdeFocusManager;
import com.intellij.pom.Navigatable;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.panels.VerticalLayout;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotEntry;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotSections;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.run.ElementPlaces;
import stau.metro.ui.LiteralText;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.accessibility.AccessibleState;
import javax.accessibility.AccessibleStateSet;
import javax.accessibility.AccessibleValue;
import javax.swing.*;
import javax.swing.border.Border;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The Summary tab of the results window: a notice naming the metrics that failed or were partial and saying why the
 * commits of some files were not counted, if any, the global line, the line of the filters ({@link SummaryFilterBar}),
 * then one row per element beyond a threshold, worst first.
 * While no level is chosen, the methods beyond a threshold are folded under their class, which is listed without a
 * severity of its own when it goes beyond no threshold; the class of a method is told by the keys of the classes and
 * interfaces of the run. With a level chosen the list is flat. When the hot spots are of two levels or more, links
 * to the right of the global line count them by level and show only those of one level; the chosen level stays
 * across refreshes while it has hot spots. Another link there counts the accepted elements and shows or hides them, as
 * Show Accepted Hot Spots does; when there are no other hot spots, one under the message shows them. The last link of
 * that row counts the files that the project excludes from the metrics and opens their list, also under the message.
 * In a comparison, Show Only Changed Rows leaves the hot spots of the elements that changed, as in the tables, and the
 * level links count those; the global line is still that of the whole run.
 * <p>
 * The filters judge each hot spot on its own. A class that does not pass them stays, without its own values, while one
 * of its methods does. The global line says what the whole run has, whatever is filtered; the level links count what
 * the filters leave, and the line of the filters says how many of all the hot spots are shown. What goes through the
 * hot spots, copies them or exports the rows shown takes those that are shown.
 * <p>
 * Grouped by package, the same rows are under those of their package and, in a run of several modules, of their module
 * ({@link HotSpotSections}), whatever the filters and the chosen level are.
 * <p>
 * The first runs of a project with many hot spots have a banner above the global line with what to do with them
 * ({@link FirstSteps}).
 * <p>
 * Next Hot Spot and Previous Hot Spot go through the hot spots listed. Its component is the navigator of the Next
 * Occurrence and Previous Occurrence of the IDE: they go through the same hot spots while the Summary is the selected
 * tab of the selected results tab, also from the editor when Stau Metro is the last tool window used.
 */
final class SummaryPanel {

    /** The border of the message without the focus: as wide as the focus line, so the text does not move */
    static final Border MESSAGE_BORDER = JBUI.Borders.empty(1);

    /** How many paths of the excluded code the tooltip of its link lists */
    private static final int MAX_EXCLUDED_PATHS = 10;

    private final JPanel root = new Root();
    // Above the hot spots, one under another: the notice of the failed and partial metrics, the first steps, and the
    // global line with the filters. They stay in it, visible or not, so that the filter keeps the focus while the hot
    // spots follow what is typed in it
    private final NoticeStrip notice = new NoticeStrip();
    private final ActionLink updateBaseline = notice.addLink(() -> this.baselineUpdate.run());
    private Runnable baselineUpdate = () -> {
    };
    private final NoticeStrip banner = new NoticeStrip();
    private final SummaryFilterBar filters;
    private Runnable showUnchanged = () -> {
    };
    private @Nullable FirstSteps firstSteps = null;
    private List<String> notices = List.of();
    // The global line without the count of the accepted elements, which is a link beside it
    private final JBLabel globalLine = new WrappingText();
    private String wholeGlobalLine = "";
    // The global line, how it goes, the link of the accepted elements, the level links and the one of the excluded
    // files. Without room for all, the words of how it goes are the first to leave and then the links go below
    private final WrappingRow top = new WrappingRow();
    private final HotSpotTrendLine trendLine = new HotSpotTrendLine();
    // That row and the filters
    private final SideBySide lines;
    private final SelectionLinks selectionLinks;
    private final ActionLink acceptedLink;
    private boolean acceptedShown = false;
    private Consumer<Boolean> showAccepted = show -> {
    };
    private final LevelLink allLink;
    private final Map<MetricLevel, LevelLink> links = new EnumMap<>(MetricLevel.class);
    private @Nullable MetricLevel chosenLevel = null;
    private @Nullable HotSpotReport report = null;
    // All the hot spots of the report, with the methods under their class
    private List<HotSpotGroup> groupedReport = List.of();
    // The elements of each level that changed in the comparison, and whether only their hot spots are shown
    private Map<MetricLevel, Set<String>> changed = Map.of();
    private boolean onlyChanged = false;
    // The hot spots that the filters judge: all of them, or only those that changed
    private List<HotSpot> hotSpots = List.of();
    // The same, with the methods under their class
    private List<HotSpotGroup> grouped = List.of();
    // Those that pass the filters, in the same order: what is shown while no level is chosen
    private List<HotSpot> filteredHotSpots = List.of();
    // Where the elements are, and whether the hot spots are grouped by it
    private ElementPlaces places = ElementPlaces.NONE;
    private boolean groupByPackage = false;
    private boolean snapshot = false;
    // Some hot spot has a design smell, whatever the chosen level: a level link does not change the columns
    private boolean smells = false;
    // The commits of the hot spots, those of the results before until the ones of the results shown are counted
    private ChangeFrequency frequency = ChangeFrequency.NONE;
    private final HotSpotTable hotSpotTable;
    // Created once: a new scroll pane on each refresh would start again at the top of the list
    private final JScrollPane scrollPane;
    private final JBLabel message = new JBLabel("", SwingConstants.CENTER);
    // What there is without hot spots: the message and a link that shows the accepted ones, when there are some hidden,
    // or those that the filters hide
    private final JPanel empty = new JPanel(new GridBagLayout());
    private final ActionLink showAcceptedLink;
    private final ActionLink showAllLink;
    // How many files the project excludes, in the row of the global line and under the message when there is no row
    private final ActionLink excludedLink = new ActionLink("", (ActionListener) e -> openExcluded());
    private final ActionLink excludedLinkBelow = new ActionLink("", (ActionListener) e -> openExcluded());
    private Runnable showExcludedList = () -> {
    };

    /** @param locate finds, in the EDT, what opens the element of a level from any thread; null when it has none */
    SummaryPanel(@NotNull BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate,
                 @NotNull BiPredicate<MetricLevel, String> showInTable) {
        this(locate, showInTable, null);
    }

    /** @param acceptances Accept... and Remove Acceptance of the menu of a hot spot; null for none */
    SummaryPanel(@NotNull BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate,
                 @NotNull BiPredicate<MetricLevel, String> showInTable, @Nullable AcceptanceActions acceptances) {
        this(locate, showInTable, acceptances, null);
    }

    /**
     * @param explain shows the explanation of the metric of a value beyond a threshold for the element of the name
     *                given, from the menu of a hot spot; null for none
     */
    SummaryPanel(@NotNull BiFunction<MetricLevel, String, @Nullable Supplier<@Nullable Navigatable>> locate,
                 @NotNull BiPredicate<MetricLevel, String> showInTable, @Nullable AcceptanceActions acceptances,
                 @Nullable BiConsumer<String, Crossing> explain) {
        hotSpotTable = new HotSpotTable(locate, showInTable, acceptances, explain);
        hotSpotTable.setMarkdownHeading(this::markdownHeading);
        scrollPane = ScrollPaneFactory.createScrollPane(hotSpotTable, true);
        message.setForeground(UIUtil.getContextHelpForeground());
        message.setFocusable(true);   // so that Tab and screen readers reach it when it is all the Summary shows
        message.setBorder(MESSAGE_BORDER);
        message.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                message.setBorder(JBUI.Borders.customLine(JBUI.CurrentTheme.Focus.focusColor(), 1));
            }

            @Override
            public void focusLost(FocusEvent e) {
                message.setBorder(MESSAGE_BORDER);
            }
        });
        updateBaseline.setVisible(false);
        showAcceptedLink = new ActionLink("", (ActionListener) e -> showAccepted.accept(true));
        final GridBagConstraints line = new GridBagConstraints();
        line.gridx = 0;
        line.weightx = 1;
        line.fill = GridBagConstraints.HORIZONTAL;   // the message is cut in a narrow window
        empty.add(message, line);
        line.fill = GridBagConstraints.NONE;
        line.insets = JBUI.insetsTop(4);
        empty.add(showAcceptedLink, line);
        showAllLink = new ActionLink("", (ActionListener) e -> showAllHotSpots());
        empty.add(showAllLink, line);
        empty.add(excludedLinkBelow, line);
        filters = new SummaryFilterBar(this::filtersChanged, this::showAllHotSpots);
        acceptedLink = new ActionLink("", (ActionListener) e -> showAccepted.accept(!acceptedShown));
        acceptedLink.setBorder(JBUI.Borders.emptyRight(12));   // it is not one of the levels
        allLink = new LevelLink("", (ActionListener) e -> choose(null));
        final List<ActionLink> lineLinks = new ArrayList<>(List.of(acceptedLink, allLink));
        for (MetricLevel level : MetricLevel.values()) {
            final LevelLink link = new LevelLink("", (ActionListener) e -> choose(level));
            links.put(level, link);
            lineLinks.add(link);
        }
        excludedLink.setVisible(false);
        excludedLinkBelow.setVisible(false);
        top.setBorder(JBUI.Borders.empty(6, 8, 2, 8));
        selectionLinks = new SelectionLinks(hotSpotTable);
        filters.addFilling(selectionLinks);
        filters.setGroupByPackage(this::setGroupByPackage);
        lines = new SideBySide(top, filters.getComponent());
        top.add(globalLine);
        trendLine.addTo(top, lines, lines::countRows);
        top.addTogether(lineLinks);
        top.addAtEnd(excludedLink);
        final NoticeStack notices = new NoticeStack();
        notices.add(notice);
        notices.add(banner);
        final JPanel north = new JPanel(new VerticalLayout(0));
        north.add(notice);
        north.add(banner);
        north.add(lines);
        root.add(north, BorderLayout.NORTH);
        // Tab leaves the table instead of moving to the next cell
        hotSpotTable.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS,
                Set.of(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0)));
        hotSpotTable.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS,
                Set.of(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK)));
    }

    @NotNull JComponent getComponent() {
        return root;
    }

    /** The notices above the hot spots, the one that matters most first, for the stack of all those of a view */
    @NotNull List<NoticeStrip> noticeStrips() {
        return List.of(notice, banner);
    }

    /** How the hot spots go in the last runs, beside their count */
    @NotNull HotSpotTrendLine trendLine() {
        return trendLine;
    }

    /** @param items gives the items of the menu of a hot spot about its metrics: Charts... and Evolution... */
    void setMetricItems(@NotNull Function<HotSpot, List<AnAction>> items) {
        hotSpotTable.setMetricItems(items);
    }

    /** @param items gives the item of the menu of a hot spot that shows what its values come from */
    void setBreakdownItems(@NotNull Function<HotSpot, List<AnAction>> items) {
        hotSpotTable.setBreakdownItems(items);
    }

    /** @param items gives the item of the menu of a hot spot that shows its dependency cycle */
    void setCycleItems(@NotNull Function<HotSpot, List<AnAction>> items) {
        hotSpotTable.setCycleItems(items);
    }

    /** @param items gives the item of the menu of a hot spot that copies a prompt for an AI assistant */
    void setPromptItems(@NotNull Function<HotSpot, List<? extends AnAction>> items) {
        hotSpotTable.setPromptItems(items);
    }

    /** What the menu of a row offers of its element, by its level and key, after the acceptances */
    void setElementItems(@NotNull BiFunction<MetricLevel, String, List<? extends AnAction>> items) {
        hotSpotTable.setElementItems(items);
    }

    /** @param show shows the accepted hot spots, or hides them: what the links of the accepted elements do */
    void setShowAccepted(@NotNull Consumer<Boolean> show) {
        showAccepted = show;
    }

    /** @param show shows the hot spots that did not change too: what Show All Rows does while they are hidden */
    void setShowUnchanged(@NotNull Runnable show) {
        showUnchanged = show;
    }

    /** @param show opens the list of the code that the project excludes: what the link that counts its files does */
    void setShowExcludedList(@NotNull Runnable show) {
        showExcludedList = show;
    }

    private void openExcluded() {
        showExcludedList.run();
    }

    /**
     * Says how many files of the results the project excludes, in a link with the list in its tooltip.
     *
     * @param files none hides the link
     * @param paths the list that excluded them, as it is written
     */
    void showExcluded(int files, @NotNull List<String> paths) {
        final List<String> tooltip = files == 0 ? List.of() : excludedTooltip(files, paths);
        for (ActionLink link : List.of(excludedLink, excludedLinkBelow)) {
            link.setVisible(files > 0);
            link.setText(MetroBundle.message("summary.excluded", NumberTexts.formatCount(files)));
            LiteralText.setToolTip(link, tooltip);
        }
        updateExcludedBelow();
        trendLine.fit();
    }

    private static List<String> excludedTooltip(int files, List<String> paths) {
        final List<String> lines = new ArrayList<>();
        lines.add(MetroBundle.message("summary.excluded.files", files, NumberTexts.formatCount(files)));
        lines.addAll(paths.stream().limit(MAX_EXCLUDED_PATHS).toList());
        if (paths.size() > MAX_EXCLUDED_PATHS) {
            lines.add(MetroBundle.message("summary.excluded.more",
                    NumberTexts.formatCount(paths.size() - MAX_EXCLUDED_PATHS)));
        }
        lines.add(MetroBundle.message("summary.excluded.open"));
        return lines;
    }

    // Under the message only when the row of the global line is not there to say it
    private void updateExcludedBelow() {
        excludedLinkBelow.setVisible(excludedLink.isVisible() && !top.isVisible());
    }

    /**
     * For the next results shown.
     *
     * @param update updates the baseline of the project with them, from the notice that says that another version of the
     *               plugin updated it; null when it cannot be done, or when no notice says so
     */
    void setBaselineUpdate(@Nullable Runnable update) {
        updateBaseline.setVisible(update != null);
        updateBaseline.setText(MetroBundle.message("baseline.update.action"));
        if (update != null) {
            baselineUpdate = update;
        }
    }

    /** @param steps what the banner of the first runs of the project offers */
    void setFirstSteps(@NotNull FirstSteps steps) {
        firstSteps = steps;
    }

    /**
     * Starts with a sort of the hot spots, the one the user chose last in a Summary, and tells each one chosen here
     * from then on: see {@link HotSpotTable#rememberSort}.
     */
    void rememberSort(@NotNull String sort, @NotNull Consumer<@NotNull String> chosen) {
        hotSpotTable.rememberSort(sort, chosen);
    }

    /** @return the hot spot of the selected row; null without one, or when the row is there only for its methods */
    @Nullable HotSpot selectedHotSpot() {
        return hasHotSpots() ? hotSpotTable.selectedHotSpot() : null;
    }

    /** @return whether the Summary lists hot spots, which Next Hot Spot and Previous Hot Spot go through */
    boolean hasHotSpots() {
        // every row is a hot spot or a class whose methods are
        return scrollPane.getParent() == root && hotSpotTable.getRowCount() > 0;
    }

    /**
     * Selects the hot spot after the selected row, or before it, as {@link HotSpotTable#selectHotSpot} does, and opens
     * it with the focus, as a double click does.
     * @return its position, counted from 1, and the number of hot spots; null when the Summary lists none
     */
    @Nullable OccurenceNavigator.OccurenceInfo goToHotSpot(boolean next) {
        final HotSpotTable.HotSpotPosition position = hasHotSpots() ? hotSpotTable.selectHotSpot(next) : null;
        if (position == null) {
            return null;
        }
        hotSpotTable.open(hotSpotTable.getSelectedRow(), true);
        // opened already: the platform only shows the position in the status bar
        return OccurenceNavigator.OccurenceInfo.position(position.index() + 1, position.count());
    }

    /**
     * The component of the Summary, the navigator of Next Occurrence and Previous Occurrence while the Summary is the
     * selected tab: they go through its hot spots as Next Hot Spot and Previous Hot Spot do, round at the ends.
     */
    private final class Root extends JPanel implements OccurenceNavigator {

        Root() {
            super(new BorderLayout());
        }

        @Override
        public boolean hasNextOccurence() {
            return hasHotSpots();
        }

        @Override
        public boolean hasPreviousOccurence() {
            return hasHotSpots();
        }

        @Override
        public @Nullable OccurenceInfo goNextOccurence() {
            return goToHotSpot(true);
        }

        @Override
        public @Nullable OccurenceInfo goPreviousOccurence() {
            return goToHotSpot(false);
        }

        @Override
        public @NotNull String getNextOccurenceActionName() {
            return MetroBundle.message("action.StauMetro.NextHotSpot.text");
        }

        @Override
        public @NotNull String getPreviousOccurenceActionName() {
            return MetroBundle.message("action.StauMetro.PreviousHotSpot.text");
        }

        // The rows are Swing state
        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }
    }

    /** A report of a run without class or interface rows: a flat list */
    void show(@NotNull HotSpotReport report) {
        show(report, Map.of());
    }

    /** @param types the classes and interfaces of the run, by key: where the methods nest while no level is chosen */
    void show(@NotNull HotSpotReport report, @NotNull Map<String, MetricLevel> types) {
        show(report, HotSpotGroups.group(report.hotSpots(), types), List.of());
    }

    /** Without the elements that changed: of results without a comparison */
    void show(@NotNull HotSpotReport report, @NotNull List<HotSpotGroup> grouped, @NotNull List<String> notices) {
        show(report, grouped, notices, Map.of(), false);
    }

    /** Without where the elements of the run are: there is no package to group them by */
    void show(@NotNull HotSpotReport report, @NotNull List<HotSpotGroup> grouped, @NotNull List<String> notices,
              @NotNull Map<MetricLevel, Set<String>> changed, boolean onlyChanged) {
        show(report, grouped, notices, changed, onlyChanged, ElementPlaces.NONE);
    }

    /**
     * @param grouped     the hot spots of the report with the methods under their class, as {@link HotSpotGroups#group}
     *                    gives them with the classes and interfaces of the run; worked out beforehand, off the EDT
     * @param notices     the lines that name the failed and partial metrics, or say that another version of the plugin
     *                    updated the baseline of the project, in plain text; none hides the notice
     * @param changed     the elements of each level that changed in the comparison, as the tables tell them
     *                    ({@link MetricTableModel#changedElements})
     * @param onlyChanged as {@link #setOnlyChanged}
     * @param places      where the elements of the run are, by which {@link #setGroupByPackage} groups them
     */
    void show(@NotNull HotSpotReport report, @NotNull List<HotSpotGroup> grouped, @NotNull List<String> notices,
              @NotNull Map<MetricLevel, Set<String>> changed, boolean onlyChanged, @NotNull ElementPlaces places) {
        this.report = report;
        groupedReport = grouped;
        this.notices = List.copyOf(notices);
        this.changed = changed;
        this.onlyChanged = onlyChanged;
        this.places = places;
        refresh(report);
    }

    /**
     * @param onlyChanged whether to show, in a comparison, only the hot spots of the elements that changed; a class
     *                    stays with its methods that did
     */
    void setOnlyChanged(boolean onlyChanged) {
        if (this.onlyChanged == onlyChanged) {
            return;
        }
        this.onlyChanged = onlyChanged;
        if (report != null && report.hasSnapshot()) {
            refresh(report);
        }
    }

    /** Puts the hot spots under their package, or in one list again. */
    void setGroupByPackage(boolean groupByPackage) {
        if (this.groupByPackage == groupByPackage) {
            return;
        }
        this.groupByPackage = groupByPackage;
        filters.showGroupedByPackage(groupByPackage);
        if (report != null && !hotSpots.isEmpty()) {
            showRows();
            keepSelectionInView();
        }
    }

    boolean isGroupByPackage() {
        return groupByPackage;
    }

    private void refresh(@NotNull HotSpotReport report) {
        // what is hidden or taken out of the hierarchy loses the focus
        final Component focused = Stream.of(message, hotSpotTable, acceptedLink, showAcceptedLink, showAllLink)
                .filter(Component::isFocusOwner).findFirst().orElse(null);
        snapshot = report.hasSnapshot();
        final boolean changedOnly = onlyChanged && snapshot;
        hotSpots = changedOnly ? report.hotSpots().stream().filter(this::isChanged).toList() : report.hotSpots();
        grouped = changedOnly ? changedGroups() : groupedReport;
        smells = report.hotSpots().stream().anyMatch(hotSpot -> !hotSpot.smells().isEmpty());
        final boolean hasHotSpots = report.hasThresholds() && !report.hotSpots().isEmpty();
        showNotice();
        showFirstSteps(report);
        top.setVisible(hasHotSpots);
        filters.getComponent().setVisible(hasHotSpots);
        lines.setVisible(hasHotSpots);
        filters.show(hotSpots, report.hotSpots());
        if (hasHotSpots) {
            wholeGlobalLine = HotSpotTexts.globalLine(report);
            final String counts = HotSpotTexts.globalCounts(report);
            globalLine.setText(LiteralText.html(counts));
            globalLine.getAccessibleContext().setAccessibleName(counts);
            LiteralText.setToolTip(globalLine, MetroBundle.message("summary.global.hint"));
            updateAcceptedLink(report);
            showFiltered();
        } else {
            message.setText(emptyText(report));
            showAcceptedLink.setText(MetroBundle.message("summary.accepted.show"));
            showAcceptedLink.setVisible(report.hasThresholds() && report.hidesAccepted());
            showAllLink.setVisible(false);
            chosenLevel = null;   // no hot spots left in it
            showBelow(empty);
        }
        updateExcludedBelow();
        keepSelectionInView();
        final Component toFocus = focusToRestore(focused);
        if (toFocus != null) {
            IdeFocusManager.getGlobalInstance().requestFocus(toFocus, true);
        }
    }

    // The filters chose other hot spots: also while a name is typed, whose field keeps the focus
    private void filtersChanged() {
        if (report != null && !report.hotSpots().isEmpty()) {
            hotSpotTable.forgetHotSpotPosition();
            showFiltered();
            keepSelectionInView();
        }
    }

    /** Turns off all that hides hot spots of the results: the filters, the chosen level and "only changed rows". */
    void showAllHotSpots() {
        filters.setFilter(HotSpotFilter.NONE);
        chosenLevel = null;
        filtersChanged();
        if (onlyChanged) {
            showUnchanged.run();
        }
    }

    // Leaves only the worst hot spots, for the banner of the first runs
    private void showWorst() {
        filters.setFilter(HotSpotFilter.NONE.withSeverity(HotSpotFilter.SeverityChoice.WORST));
        chosenLevel = null;
        filtersChanged();
    }

    // The hot spots that the filters leave, and the links that count them by level
    private void showFiltered() {
        filteredHotSpots = filters.filter().isActive() ? filters.filter().apply(hotSpots) : hotSpots;
        updateLevelLinks();
        showRows();
    }

    // The rows of the hot spots to show, how many they are and, when there are none, why
    private void showRows() {
        final List<HotSpotGroup> shown = shownGroups();
        hotSpotTable.setOpening(opening());
        hotSpotTable.show(shownEntries(shown), snapshot, smells, frequency);
        final int count = shownHotSpots().size();
        final int all = report == null ? 0 : report.hotSpots().size();
        filters.showCount(count == all ? null : MetroBundle.message("summary.filter.shown",
                        NumberTexts.formatCount(count), NumberTexts.formatCount(all)),
                MetroBundle.message("summary.filter.hidden", NumberTexts.formatCount(all - count), whatHides()));
        trendLine.fit();
        selectionLinks.refresh();
        if (shown.isEmpty()) {
            message.setText(hotSpots.isEmpty() ? MetroBundle.message("summary.no.changed.hot.spots")
                    : MetroBundle.message("summary.filter.none", whatHides()));
            showAcceptedLink.setVisible(false);   // the one of the global line shows them
            showAllLink.setText(MetroBundle.message("ui.rows.show-all"));
            showAllLink.setVisible(true);
            showBelow(empty);
        } else {
            showBelow(scrollPane);
        }
    }

    // The names of all that hides hot spots of the results
    private @Nls String whatHides() {
        final List<String> names = new ArrayList<>(filters.activeFilters());
        if (chosenLevel != null) {
            names.add(MetroBundle.message("summary.filter.category", LevelNames.pluralName(chosenLevel)));
        }
        if (onlyChanged && snapshot) {
            names.add(MetroBundle.message("ui.only-changed.action"));
        }
        return String.join(" · ", names);
    }

    // The table or the message that takes its place
    private void showBelow(JComponent component) {
        if (component.getParent() != root) {
            root.remove(component == empty ? scrollPane : empty);
            root.add(component, BorderLayout.CENTER);
        }
        root.revalidate();
        root.repaint();
    }

    private void showFirstSteps(@NotNull HotSpotReport report) {
        if (firstSteps != null) {
            firstSteps.show(banner, report, this::showWorst, () -> leaveBanner(() -> showFirstSteps(report)),
                    () -> leaveBanner(banner::beSilent));
        }
    }

    // The link that had the focus goes, and the focus goes to the hot spots
    private void leaveBanner(@NotNull Runnable change) {
        final boolean focused = UIUtil.isFocusAncestor(banner);
        change.run();
        if (focused) {
            IdeFocusManager.getGlobalInstance().requestFocus(hotSpotTable, true);
        }
    }

    private boolean isChanged(@NotNull HotSpot hotSpot) {
        return changed.getOrDefault(hotSpot.level(), Set.of()).contains(hotSpot.element());
    }

    // The groups with a hot spot that changed, without the methods that did not. A class that did not and has a method
    // that did stays as what it is, not as one that is there only for its methods
    private List<HotSpotGroup> changedGroups() {
        final List<HotSpotGroup> groups = new ArrayList<>();
        for (HotSpotGroup group : groupedReport) {
            final List<HotSpot> methods = group.methods().stream().filter(this::isChanged).toList();
            if (!methods.isEmpty() || group.hotSpot() != null && isChanged(group.hotSpot())) {
                groups.add(new HotSpotGroup(group.level(), group.element(), group.hotSpot(), methods));
            }
        }
        return groups;
    }

    // What the Summary says without hot spots and, when the profile has no thresholds, the button that sets them
    private static @Nls String emptyText(@NotNull HotSpotReport report) {
        final String text = HotSpotTexts.emptySummary(report);
        return report.hasThresholds() || report.profileHasThresholds() ? text
                : MetroBundle.message("summary.no.thresholds.hint", text);
    }

    /**
     * The commits that changed the files of the hot spots shown, which are counted once these are shown: their columns
     * appear with the first ones, and a notice says why some have none. They stay until the next ones come, also while
     * other results are shown, so that the columns do not come and go.
     */
    void showFrequency(@NotNull ChangeFrequency frequency) {
        if (frequency.equals(this.frequency)) {
            return;
        }
        this.frequency = frequency;
        showNotice();
        if (scrollPane.getParent() != root) {
            return;   // no hot spots, or none that the filters leave: the next ones shown take it
        }
        hotSpotTable.showFrequency(shownEntries(shownGroups()), snapshot, smells, frequency);
    }

    @NotNull ChangeFrequency frequency() {
        return frequency;
    }

    // The metrics that failed or are partial and, with hot spots, why the commits of some were not counted
    private List<String> shownNotices() {
        if (hotSpots.isEmpty() || frequency.problems().isEmpty()) {
            return notices;
        }
        final List<String> lines = new ArrayList<>(notices);
        lines.addAll(frequency.problems());
        return lines;
    }

    private void showNotice() {
        final List<String> lines = shownNotices();
        if (lines.isEmpty()) {
            notice.beSilent();
        } else {
            notice.say(true, lines);
        }
    }

    // The scroll position stays across a refresh; the selected hot spot, when it is still there, is kept in view. When
    // it is gone (it was accepted, say) the view stays where it was. So it does when the viewport has no height, as in
    // a Summary that is not shown: its layout would put the row at the top edge.
    private void keepSelectionInView() {
        final int row = hotSpotTable.getSelectedRow();
        if (row >= 0 && scrollPane.getParent() == root && scrollPane.getViewport().getExtentSize().height > 0) {
            root.validate();   // so that the table has the size of its new rows
            hotSpotTable.scrollRectToVisible(hotSpotTable.getCellRect(row, 0, true));
        }
    }

    // The count of the accepted elements, which shows them, or hides them when they are shown; none without any
    private void updateAcceptedLink(HotSpotReport report) {
        final String accepted = HotSpotTexts.accepted(report);
        acceptedShown = report.acceptedShown();
        acceptedLink.setVisible(accepted != null);
        acceptedLink.setText(accepted == null ? "" : StringUtil.capitalize(accepted));
        LiteralText.setToolTip(acceptedLink,
                MetroBundle.message(acceptedShown ? "summary.accepted.hide" : "summary.accepted.show"));
    }

    // The counts by level, when they are of two levels or more; a chosen level left without hot spots goes back to All.
    // They are of the hot spots that the filters leave. A level of which they leave none keeps its link, with a zero, so
    // that the links do not come and go, nor the chosen one is lost, while a name is typed
    private void updateLevelLinks() {
        final Map<MetricLevel, Integer> counts = new EnumMap<>(MetricLevel.class);
        hotSpots.forEach(hotSpot -> counts.put(hotSpot.level(), 0));
        filteredHotSpots.forEach(hotSpot -> counts.merge(hotSpot.level(), 1, Integer::sum));
        if (chosenLevel != null && !counts.containsKey(chosenLevel)) {
            chosenLevel = null;
        }
        for (Map.Entry<MetricLevel, LevelLink> entry : links.entrySet()) {
            final Integer count = counts.get(entry.getKey());
            entry.getValue().setVisible(count != null && counts.size() >= 2);
            if (count != null) {
                entry.getValue().setText(MetroBundle.message("summary.level.count",
                        StringUtil.capitalize(LevelNames.pluralName(entry.getKey())), NumberTexts.formatCount(count)));
            }
        }
        allLink.setText(MetroBundle.message("summary.level.all"));   // the language may have changed, as for the others
        allLink.setVisible(counts.size() >= 2);
        updateBold();
        trendLine.fit();
    }

    private void choose(@Nullable MetricLevel level) {
        chosenLevel = level;
        hotSpotTable.forgetHotSpotPosition();
        updateBold();
        showRows();
        keepSelectionInView();
    }

    private void updateBold() {
        allLink.setChosen(chosenLevel == null);
        links.forEach((level, link) -> link.setChosen(level == chosenLevel));
    }

    /**
     * A level link, in bold when it is the chosen one, and selected for screen readers; the bold follows a change of
     * the theme or the font size
     */
    private static final class LevelLink extends ActionLink {
        private boolean chosen = false;

        LevelLink(@NotNull String text, @NotNull ActionListener listener) {
            super(text, listener);
        }

        void setChosen(boolean chosen) {
            final boolean changed = this.chosen != chosen;
            this.chosen = chosen;
            applyStyle();
            if (changed && accessibleContext != null) {
                accessibleContext.firePropertyChange(AccessibleContext.ACCESSIBLE_STATE_PROPERTY,
                        chosen ? null : AccessibleState.SELECTED, chosen ? AccessibleState.SELECTED : null);
            }
        }

        // As the one of ActionLink, a hyperlink without a value, with the selected state of the chosen link
        @Override
        public AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleAbstractButton() {
                    @Override
                    public AccessibleRole getAccessibleRole() {
                        return AccessibleRole.HYPERLINK;
                    }

                    @Override
                    public AccessibleValue getAccessibleValue() {
                        return null;
                    }

                    @Override
                    public AccessibleStateSet getAccessibleStateSet() {
                        final AccessibleStateSet states = super.getAccessibleStateSet();
                        if (chosen) {
                            states.add(AccessibleState.SELECTED);
                        }
                        return states;
                    }
                };
            }
            return accessibleContext;
        }

        @Override
        public void updateUI() {
            setFont(null);   // so that the look and feel installs its font, which is then made bold or plain
            super.updateUI();
            applyStyle();
        }

        private void applyStyle() {
            final Font font = getFont();
            if (font != null) {
                setFont(font.deriveFont(chosen ? Font.BOLD : Font.PLAIN));
            }
        }
    }

    // The hot spots shown, worst first
    private List<HotSpot> shownHotSpots() {
        return chosenLevel == null ? filteredHotSpots
                : filteredHotSpots.stream().filter(hotSpot -> hotSpot.level() == chosenLevel).toList();
    }

    // The same, with the methods under their class, or those of the chosen level, flat, in the same order
    private List<HotSpotGroup> shownGroups() {
        if (chosenLevel != null) {
            return HotSpotGroups.group(shownHotSpots(), Map.of());
        }
        return filters.filter().isActive() ? HotSpotGroups.keep(grouped, filteredHotSpots) : grouped;
    }

    // The rows of the table: the groups, under their package if so asked
    private List<? extends HotSpotEntry> shownEntries(List<HotSpotGroup> groups) {
        return groupByPackage ? HotSpotSections.of(groups, groupedReport, places) : groups;
    }

    // What a filter found is not left folded in a closed class
    private RowExpansion.Opening opening() {
        return !filters.filter().isActive() ? RowExpansion.Opening.AS_LEFT
                : filters.filter().isOfTheWorst() ? RowExpansion.Opening.ALL : RowExpansion.Opening.FOUND;
    }

    /**
     * The elements of the hot spots shown, by level, when the filters or the chosen level hide some of the others: what
     * "only the rows shown" exports while the Summary is the selected tab. Null when they hide none, as then the rows
     * shown are those of the tables.
     */
    @Nullable Map<MetricLevel, List<String>> filteredElements() {
        if (hotSpots.isEmpty() || shownHotSpots().size() == hotSpots.size()) {
            return null;
        }
        final Map<MetricLevel, List<String>> elements = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : MetricLevel.values()) {
            elements.put(level, new ArrayList<>());
        }
        shownHotSpots().forEach(hotSpot -> elements.get(hotSpot.level()).add(hotSpot.element()));
        return elements;
    }

    /** Where the focus goes once show has rebuilt the panel, given the component that had it before: see below. */
    @Nullable Component focusToRestore(@Nullable Component focusedBefore) {
        return focusAfterRefresh(focusedBefore, root, message, hotSpotTable);
    }

    /**
     * Where the focus goes after a refresh: nowhere if the Summary did not have it, the same component if it is still
     * shown, otherwise the first fallback that is shown (the message when the refresh left nothing else).
     */
    static @Nullable Component focusAfterRefresh(@Nullable Component focused, @NotNull Container root,
                                                 @NotNull Component... fallbacks) {
        if (focused == null) {
            return null;
        }
        if (focused.isVisible() && SwingUtilities.isDescendingFrom(focused, root)) {
            return focused;
        }
        for (Component fallback : fallbacks) {
            if (SwingUtilities.isDescendingFrom(fallback, root)) {
                return fallback;
            }
        }
        return null;
    }

    /// What takes the keyboard when the Summary comes to the sight: its rows or, without any, what it says.
    @NotNull JComponent getPreferredFocus() {
        return empty.getParent() == root ? message : hotSpotTable;
    }

    @NotNull HotSpotTable hotSpotTable() {
        return hotSpotTable;
    }

    /** @param level null for the All link */
    @NotNull ActionLink levelLink(@Nullable MetricLevel level) {
        return level == null ? allLink : links.get(level);
    }

    boolean levelLinksShown() {
        return allLink.isVisible();
    }

    /** The link that counts the accepted elements and shows or hides them; not visible without any */
    @NotNull ActionLink acceptedLink() {
        return acceptedLink;
    }

    /** The link that counts the files that the project excludes: in the row of the global line, or under the message */
    @NotNull ActionLink excludedLink() {
        return top.isVisible() ? excludedLink : excludedLinkBelow;
    }

    /** The link that shows the accepted hot spots under the message; not visible when there are none to show */
    @NotNull ActionLink showAcceptedLink() {
        return showAcceptedLink;
    }

    /** The global line, with the count of the accepted elements */
    @NotNull String globalLineText() {
        return wholeGlobalLine;
    }

    /**
     * What Copy as Markdown puts above the rows: the global line and, when something hides hot spots (a filter, the
     * category chosen or "only changed rows"), how many are left and what hides the others
     */
    @NotNull String markdownHeading() {
        final int count = shownHotSpots().size();
        final int all = report == null ? 0 : report.hotSpots().size();
        return count == all ? wholeGlobalLine
                : MetroBundle.message("summary.joined", wholeGlobalLine, MetroBundle.message("summary.joined",
                MetroBundle.message("summary.filter.shown", NumberTexts.formatCount(count),
                        NumberTexts.formatCount(all)), whatHides()));
    }

    /** The line of the filters above the hot spots */
    @NotNull SummaryFilterBar filters() {
        return filters;
    }

    /** The link that shows all the hot spots under the message that the filters leave none */
    @NotNull ActionLink showAllLink() {
        return showAllLink;
    }

    /** The banner of the first runs; null while it has nothing to say */
    @Nullable NoticeStrip firstStepsBanner() {
        return banner.hasToSay() ? banner : null;
    }

    /** The lines of the notice above the hot spots, in plain text; empty when it has nothing to say */
    @NotNull List<String> noticeLines() {
        return notice.lines();
    }

    /** What can be done with the selected hot spot */
    @NotNull SelectionLinks selectionLinks() {
        return selectionLinks;
    }

    @Nullable String messageText() {
        return empty.getParent() == root ? message.getText() : null;
    }
}
