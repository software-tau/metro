package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.ide.OccurenceNavigator;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.wm.IdeFocusManager;
import com.intellij.pom.Navigatable;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.LiteralText;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.accessibility.AccessibleState;
import javax.accessibility.AccessibleStateSet;
import javax.accessibility.AccessibleValue;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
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
 * commits of some files were not counted, if any, the global line, then one row per element beyond a threshold, worst
 * first.
 * While no level is chosen, the methods beyond a threshold are folded under their class, which is listed without a
 * severity of its own when it goes beyond no threshold; the class of a method is told by the keys of the classes and
 * interfaces of the run. With a level chosen the list is flat. When the hot spots are of two levels or more, links
 * to the right of the global line count them by level and show only those of one level; the chosen level stays
 * across refreshes while it has hot spots. Another link there counts the accepted elements and shows or hides them, as
 * Show Accepted Hot Spots does; when there are no other hot spots, one under the message shows them.
 * In a comparison, Show Only Changed Rows leaves the hot spots of the elements that changed, as in the tables, and the
 * level links count those; the global line is still that of the whole run.
 * <p>
 * Next Hot Spot and Previous Hot Spot go through the hot spots listed. Its component is the navigator of the Next
 * Occurrence and Previous Occurrence of the IDE: they go through the same hot spots while the Summary is the selected
 * tab of the selected results tab, also from the editor when Stau Metro is the last tool window used.
 */
final class SummaryPanel {

    /** The border of the message without the focus: as wide as the focus line, so the text does not move */
    static final Border MESSAGE_BORDER = JBUI.Borders.empty(1);

    private final JPanel root = new Root();
    // The notice of the failed and partial metrics above what the Summary shows
    private final JPanel north = new JPanel(new BorderLayout());
    private final JBLabel notice = createNotice();
    private List<String> notices = List.of();
    // The global line without the count of the accepted elements, which is a link beside it
    private final JBLabel globalLine = new JBLabel();
    private String wholeGlobalLine = "";
    // The global line and, to its right, the link of the accepted elements and the level links
    private final JPanel top = new JPanel(new BorderLayout());
    private final JPanel lineLinks = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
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
    // The hot spots shown: all of them, or only those that changed
    private List<HotSpot> hotSpots = List.of();
    // The same, with the methods under their class: what is shown while no level is chosen
    private List<HotSpotGroup> grouped = List.of();
    private boolean snapshot = false;
    // Some hot spot has a design smell, whatever the chosen level: a level link does not change the columns
    private boolean smells = false;
    // The commits of the hot spots, those of the results before until the ones of the results shown are counted
    private ChangeFrequency frequency = ChangeFrequency.NONE;
    private final HotSpotTable hotSpotTable;
    // Created once: a new scroll pane on each refresh would start again at the top of the list
    private final JScrollPane scrollPane;
    private final JBLabel message = new JBLabel("", SwingConstants.CENTER);
    // What there is without hot spots: the message and, when there are accepted ones hidden, a link that shows them
    private final JPanel empty = new JPanel(new GridBagLayout());
    private final ActionLink showAcceptedLink;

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
        hotSpotTable.setMarkdownHeading(this::globalLineText);
        scrollPane = ScrollPaneFactory.createScrollPane(hotSpotTable);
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
        showAcceptedLink = new ActionLink("", (ActionListener) e -> showAccepted.accept(true));
        final GridBagConstraints line = new GridBagConstraints();
        line.gridx = 0;
        line.weightx = 1;
        line.fill = GridBagConstraints.HORIZONTAL;   // the message is cut in a narrow window
        empty.add(message, line);
        line.fill = GridBagConstraints.NONE;
        line.insets = JBUI.insetsTop(4);
        empty.add(showAcceptedLink, line);
        globalLine.setBorder(JBUI.Borders.empty(8, 8, 4, 8));
        acceptedLink = new ActionLink("", (ActionListener) e -> showAccepted.accept(!acceptedShown));
        acceptedLink.setBorder(JBUI.Borders.emptyRight(12));   // it is not one of the levels
        lineLinks.add(acceptedLink);
        allLink = new LevelLink("", (ActionListener) e -> choose(null));
        lineLinks.add(allLink);
        for (MetricLevel level : MetricLevel.values()) {
            final LevelLink link = new LevelLink("", (ActionListener) e -> choose(level));
            links.put(level, link);
            lineLinks.add(link);
        }
        lineLinks.setBorder(JBUI.Borders.empty(8, 0, 4, 8));
        top.add(globalLine, BorderLayout.WEST);
        top.add(lineLinks, BorderLayout.CENTER);   // cut at the right when the window is narrow
        // Tab leaves the table instead of moving to the next cell
        hotSpotTable.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS,
                Set.of(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0)));
        hotSpotTable.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS,
                Set.of(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK)));
    }

    @NotNull JComponent getComponent() {
        return root;
    }

    /** @param items gives the items of the menu of a hot spot about its metrics: Charts... and Evolution... */
    void setMetricItems(@NotNull Function<HotSpot, List<AnAction>> items) {
        hotSpotTable.setMetricItems(items);
    }

    /** @param show shows the accepted hot spots, or hides them: what the links of the accepted elements do */
    void setShowAccepted(@NotNull Consumer<Boolean> show) {
        showAccepted = show;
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

    /**
     * A notice of the results, as the one of failed and partial metrics above the Summary: a warning icon at the top of
     * its lines, which {@link #noticeText} gives it. The results view uses one for what its run covers.
     */
    static @NotNull JBLabel createNotice() {
        final JBLabel label = new WrappingLabel();
        label.setIcon(AllIcons.General.Warning);
        label.setBorder(JBUI.Borders.empty(8, 8, 0, 8));
        label.setVerticalTextPosition(SwingConstants.TOP);
        return label;
    }

    /**
     * A label whose HTML text wraps to the width it is given, as a notice at the top of a narrow tool window, and that
     * asks for the height of its wrapped lines; a label asks for that of its lines unwrapped, so the rest would be cut.
     * The height follows the width from the layout after the one that changed it, which a change of width asks for once
     * that one has ended: it marks its containers valid at its end, and a request made in it was lost, so that the last
     * lines were over the counts below.
     * {@link JBLabel#setAllowAutoWrapping} wraps only a copyable label, which shows its text in an editor pane.
     */
    private static final class WrappingLabel extends JBLabel {

        @Override
        public Dimension getPreferredSize() {
            if (isPreferredSizeSet() || !(getClientProperty(BasicHTML.propertyKey) instanceof View view)) {
                return super.getPreferredSize();
            }
            // The size of the lines unwrapped, which the view gives once laid out at their width again. Asked of the
            // view of the document: the one of the label answers the width it was last laid out at
            final float unwrappedWidth = view.getViewCount() == 0 ? view.getPreferredSpan(View.X_AXIS)
                    : view.getView(0).getPreferredSpan(View.X_AXIS);
            view.setSize(unwrappedWidth, 0);
            final Dimension size = super.getPreferredSize();
            final Insets insets = getInsets();
            final Icon icon = getIcon();
            final int textWidth = getWidth() - insets.left - insets.right
                    - (icon == null ? 0 : icon.getIconWidth() + getIconTextGap());
            if (textWidth <= 0 || textWidth >= unwrappedWidth) {
                return size;
            }
            view.setSize(textWidth, 0);
            final int textHeight = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
            final int iconHeight = icon == null ? 0 : icon.getIconHeight();
            return new Dimension(size.width, Math.max(textHeight, iconHeight) + insets.top + insets.bottom);
        }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            final boolean otherWidth = width != getWidth();
            super.setBounds(x, y, width, height);
            if (otherWidth && getClientProperty(BasicHTML.propertyKey) != null) {
                SwingUtilities.invokeLater(this::revalidate);
            }
        }
    }

    /**
     * The text of a notice: its lines, given in plain text, one under another. They are escaped, as they may hold names
     * that come from the data, such as a branch or a metric.
     */
    static @NotNull @Nls String noticeText(@NotNull List<String> lines) {
        return LiteralText.html(lines);
    }

    /** @param types the classes and interfaces of the run, by key: where the methods nest while no level is chosen */
    void show(@NotNull HotSpotReport report, @NotNull Map<String, MetricLevel> types) {
        show(report, HotSpotGroups.group(report.hotSpots(), types), List.of());
    }

    /** Without the elements that changed: of results without a comparison */
    void show(@NotNull HotSpotReport report, @NotNull List<HotSpotGroup> grouped, @NotNull List<String> notices) {
        show(report, grouped, notices, Map.of(), false);
    }

    /**
     * @param grouped     the hot spots of the report with the methods under their class, as {@link HotSpotGroups#group}
     *                    gives them with the classes and interfaces of the run; worked out beforehand, off the EDT
     * @param notices     the lines that name the failed and partial metrics, or say that another version of the plugin
     *                    updated the baseline of the project, in plain text; none hides the notice
     * @param changed     the elements of each level that changed in the comparison, as the tables tell them
     *                    ({@link MetricTableModel#changedElements})
     * @param onlyChanged as {@link #setOnlyChanged}
     */
    void show(@NotNull HotSpotReport report, @NotNull List<HotSpotGroup> grouped, @NotNull List<String> notices,
              @NotNull Map<MetricLevel, Set<String>> changed, boolean onlyChanged) {
        this.report = report;
        groupedReport = grouped;
        this.notices = List.copyOf(notices);
        this.changed = changed;
        this.onlyChanged = onlyChanged;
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

    private void refresh(@NotNull HotSpotReport report) {
        // removeAll takes the focused component out of the hierarchy
        final Component focused = Stream.of(message, hotSpotTable, acceptedLink, showAcceptedLink)
                .filter(Component::isFocusOwner).findFirst().orElse(null);
        snapshot = report.hasSnapshot();
        final boolean filtered = onlyChanged && snapshot;
        hotSpots = filtered ? report.hotSpots().stream().filter(this::isChanged).toList() : report.hotSpots();
        grouped = filtered ? changedGroups() : groupedReport;
        smells = report.hotSpots().stream().anyMatch(hotSpot -> !hotSpot.smells().isEmpty());
        root.removeAll();
        north.removeAll();
        showNotice();
        if (!report.hasThresholds() || report.hotSpots().isEmpty()) {
            message.setText(emptyText(report));
            showAcceptedLink.setText(MetroBundle.message("summary.accepted.show"));
            showAcceptedLink.setVisible(report.hasThresholds() && report.hidesAccepted());
            chosenLevel = null;   // no hot spots left in it
            root.add(empty, BorderLayout.CENTER);
        } else {
            wholeGlobalLine = HotSpotTexts.globalLine(report);
            globalLine.setText(HotSpotTexts.globalCounts(report));
            LiteralText.setToolTip(globalLine, MetroBundle.message("summary.global.hint"));
            updateAcceptedLink(report);
            updateLevelLinks();
            north.add(top, BorderLayout.CENTER);
            hotSpotTable.show(shownGroups(), snapshot, smells, frequency);
            if (grouped.isEmpty()) {
                message.setText(MetroBundle.message("summary.no.changed.hot.spots"));
                showAcceptedLink.setVisible(false);   // the one of the global line shows them
                root.add(empty, BorderLayout.CENTER);
            } else {
                root.add(scrollPane, BorderLayout.CENTER);
            }
        }
        if (north.getComponentCount() > 0) {
            root.add(north, BorderLayout.NORTH);
        }
        root.revalidate();
        root.repaint();
        keepSelectionInView();
        final Component toFocus = focusToRestore(focused);
        if (toFocus != null) {
            IdeFocusManager.getGlobalInstance().requestFocus(toFocus, true);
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
        if (scrollPane.getParent() != root) {
            return;   // no hot spots: the next ones take it
        }
        showNotice();
        hotSpotTable.showFrequency(shownGroups(), snapshot, smells, frequency);
        root.revalidate();
        root.repaint();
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
            north.remove(notice);
        } else {
            notice.setText(noticeText(lines));
            north.add(notice, BorderLayout.NORTH);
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
        acceptedLink.setText(accepted == null ? "" : accepted);
        LiteralText.setToolTip(acceptedLink,
                MetroBundle.message(acceptedShown ? "summary.accepted.hide" : "summary.accepted.show"));
    }

    // The counts by level, when they are of two levels or more; a chosen level left without hot spots goes back to All
    private void updateLevelLinks() {
        final Map<MetricLevel, Integer> counts = new EnumMap<>(MetricLevel.class);
        for (HotSpot hotSpot : hotSpots) {
            counts.merge(hotSpot.level(), 1, Integer::sum);
        }
        if (chosenLevel != null && !counts.containsKey(chosenLevel)) {
            chosenLevel = null;
        }
        for (Map.Entry<MetricLevel, LevelLink> entry : links.entrySet()) {
            final Integer count = counts.get(entry.getKey());
            entry.getValue().setVisible(count != null && counts.size() >= 2);
            if (count != null) {
                entry.getValue().setText(MetroBundle.message("summary.level.count",
                        LevelNames.pluralName(entry.getKey()), NumberTexts.formatCount(count)));
            }
        }
        allLink.setText(MetroBundle.message("summary.level.all"));   // the language may have changed, as for the others
        allLink.setVisible(counts.size() >= 2);
        updateBold();
    }

    private void choose(@Nullable MetricLevel level) {
        chosenLevel = level;
        hotSpotTable.forgetHotSpotPosition();
        updateBold();
        hotSpotTable.show(shownGroups(), snapshot, smells, frequency);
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

    // The hot spots shown, with the methods under their class, or those of the chosen level, flat, in the same order
    private List<HotSpotGroup> shownGroups() {
        return chosenLevel == null ? grouped
                : HotSpotGroups.group(hotSpots.stream().filter(hotSpot -> hotSpot.level() == chosenLevel).toList(),
                Map.of());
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

    /** The link that shows the accepted hot spots under the message; not visible when there are none to show */
    @NotNull ActionLink showAcceptedLink() {
        return showAcceptedLink;
    }

    /** The global line, with the count of the accepted elements: what Copy as Markdown puts above the rows */
    @NotNull String globalLineText() {
        return wholeGlobalLine;
    }

    /** The lines of the notice above the hot spots, in plain text; empty when it is not shown */
    @NotNull List<String> noticeLines() {
        return notice.getParent() == north && north.getParent() == root ? shownNotices() : List.of();
    }

    @Nullable String messageText() {
        return empty.getParent() == root ? message.getText() : null;
    }
}
