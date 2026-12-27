package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.util.Alarm;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.DetectedSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.SmellTexts;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.thresholds.Severity;
import stau.metro.ui.LiteralText;
import stau.metro.ui.results.ChoiceLink.Choice;
import stau.metro.ui.results.HotSpotFilter.SeverityChoice;

import javax.swing.JComponent;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/// The line above the hot spots of the Summary with its filters: the field of the names, as in the other tabs, and a
/// link for the severity, the metric and the design smell. The first two are there only when they have something to choose
/// among the hot spots of the run, or while they hide some of them. That of the smells always is: when the run did not
/// measure what tells them, its list finds them, as nothing else says that there are such things. Then whether the hot
/// spots are grouped by package, how many are shown when some are hidden, with what shows them all, and what can be done
/// with the selected one.
///
/// The filters stay when other hot spots come. One whose choice none of them has is dropped, as it would hide them all
/// for a reason that is no longer to be seen; the name stays, as it does in the tables.
///
/// What is typed in the field filters at once, but for many hot spots, whose rows take a moment to build: those wait for
/// the typing to pause, as the tables do, or for Enter or Esc.
final class SummaryFilterBar {

    /// From how many hot spots on the name waits for the typing to pause
    static final int HOT_SPOTS_THAT_WAIT = 500;

    private final SearchTextField nameField = new SearchTextField(false);
    private final ChoiceLink<SeverityChoice> severityLink;
    private final ChoiceLink<String> metricLink;
    private final ChoiceLink<DesignSmell> smellLink;
    private final JBCheckBox groupByPackage = new JBCheckBox();
    private final ShownCount shownCount;
    private final WrappingRow row = new WrappingRow();
    private final Runnable changed;
    private HotSpotFilter filter = HotSpotFilter.NONE;
    // Whether the field is given its text here, not by the user
    private boolean settingName = false;
    private @Nullable Alarm typing = null;
    // The hot spots that the filters judge, and the metrics and the smells of all those of the results, with the hot
    // spots that each one has
    private List<HotSpot> hotSpots = List.of();
    private List<Metric> metrics = List.of();
    private Set<DesignSmell> smells = Set.of();
    private boolean severities = false;
    private boolean worstOffered = false;
    // Calculates the design smells, when the results do not have what tells them
    private @Nullable Runnable findSmells = null;
    private Consumer<Boolean> grouped = group -> {
    };

    /// @param changed runs after the user changed a filter
    /// @param showAll turns off all that hides hot spots, also what is not of this line
    SummaryFilterBar(@NotNull Runnable changed, @NotNull Runnable showAll) {
        this.changed = changed;
        nameField.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent event) {
                if (!settingName) {
                    nameTyped();
                }
            }
        });
        nameField.addKeyboardListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.VK_ENTER || event.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    choose(filter);
                }
            }
        });
        severityLink = new ChoiceLink<>(this::severityChoices, value -> choose(filter.withSeverity(
                Objects.requireNonNullElse(value, SeverityChoice.ALL))));
        metricLink = new ChoiceLink<>(this::metricChoices, value -> choose(filter.withMetric(value)));
        smellLink = new ChoiceLink<>(this::smellChoices, value -> choose(filter.withSmell(value)));
        smellLink.setOtherItems(this::itemsWithoutSmells);
        smellLink.setAutoHideOnDisable(false);
        groupByPackage.addActionListener(event -> grouped.accept(groupByPackage.isSelected()));
        shownCount = new ShownCount(event -> showAll.run());
        row.setBorder(border());
        row.addField(nameField);
        row.add(severityLink);
        row.add(metricLink);
        row.add(smellLink);
        row.add(groupByPackage);
        row.add(shownCount);
    }

    /// The one of the line of the filters of every tab.
    static @NotNull Border border() {
        return JBUI.Borders.empty(2, 4, 4, 0);
    }

    @NotNull WrappingRow getComponent() {
        return row;
    }

    /// Adds what takes the rest of the line.
    void addFilling(@NotNull JComponent component) {
        row.addFilling(component);
    }

    /// @param grouped is told whether to group the hot spots by package, when the user says so here
    void setGroupByPackage(@NotNull Consumer<Boolean> grouped) {
        this.grouped = grouped;
    }

    void showGroupedByPackage(boolean group) {
        groupByPackage.setSelected(group);
    }

    /// For the next hot spots that [#show] takes.
    ///
    /// @param findSmells calculates the design smells; null when the results have what tells them, or without a way to do
    ///                   it
    void setFindSmells(@Nullable Runnable findSmells) {
        this.findSmells = findSmells;
    }

    @NotNull HotSpotFilter filter() {
        return filter;
    }

    /// The lifetime of the view: while it lasts the name may wait for the typing to pause. Without one it never does.
    void setViewLifetime(@NotNull Disposable lifetime) {
        final Alarm alarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, lifetime);
        typing = alarm;
        Disposer.register(lifetime, () -> {
            if (typing == alarm) {
                typing = null;
            }
        });
    }

    private void nameTyped() {
        if (typing == null || hotSpots.size() < HOT_SPOTS_THAT_WAIT) {
            choose(filter);
            return;
        }
        typing.cancelAllRequests();
        typing.addRequest(() -> choose(filter), MetricsDisplay.FILTER_DELAY_MILLIS);
    }

    // For tests: what waits for the typing to pause, null without a view
    @Nullable Alarm typing() {
        return typing;
    }

    // What the user chose in the line, with the name as the field has it
    private void choose(HotSpotFilter chosen) {
        if (typing != null) {
            typing.cancelAllRequests();
        }
        final HotSpotFilter newFilter = chosen.withName(nameField.getText().trim());
        if (newFilter.equals(filter)) {
            return;
        }
        filter = newFilter;
        refreshLinks();
        changed.run();
    }

    /// Changes the filters without telling it, for whoever shows the hot spots again after it.
    void setFilter(@NotNull HotSpotFilter newFilter) {
        if (typing != null) {
            typing.cancelAllRequests();
        }
        filter = newFilter;
        settingName = true;
        try {
            if (!nameField.getText().trim().equals(newFilter.name())) {
                nameField.setText(newFilter.name());
            }
        } finally {
            settingName = false;
        }
        refreshLinks();
    }

    /// Takes the hot spots to filter, dropping the choices that none of those of the results has, and its texts in the
    /// language of the plugin.
    ///
    /// @param judged    those that the filters judge
    /// @param ofResults all of the results, also those that "only changed rows" hides: what can be chosen
    void show(@NotNull List<HotSpot> judged, @NotNull List<HotSpot> ofResults) {
        hotSpots = judged;
        metrics = metricsOf(ofResults);
        smells = EnumSet.noneOf(DesignSmell.class);
        final Set<Severity> found = EnumSet.noneOf(Severity.class);
        for (HotSpot hotSpot : ofResults) {
            found.add(hotSpot.severity());
            hotSpot.smells().stream().map(DetectedSmell::smell).forEach(smells::add);
        }
        severities = found.contains(Severity.ERROR) && found.size() > 1;
        worstOffered = ofResults.size() > HotSpotFilter.WORST_COUNT;
        final boolean severityStays = switch (filter.severity()) {
            case ALL -> true;
            case ERRORS -> found.contains(Severity.ERROR);
            case WARNINGS -> found.stream().anyMatch(severity -> severity != Severity.ERROR);
            case WORST -> worstOffered;
        };
        filter = new HotSpotFilter(filter.name(), severityStays ? filter.severity() : SeverityChoice.ALL,
                chosenMetric() == null ? null : filter.metricId(),
                filter.smell() != null && smells.contains(filter.smell()) ? filter.smell() : null);
        refreshTexts();
        refreshLinks();
    }

    // Those of each category together, and in it first the ones with more hot spots
    private static List<Metric> metricsOf(List<HotSpot> hotSpots) {
        final Map<String, Metric> found = new HashMap<>();
        final Map<String, Integer> counts = new HashMap<>();
        for (HotSpot hotSpot : hotSpots) {
            for (Crossing crossing : hotSpot.crossings()) {
                found.putIfAbsent(crossing.metric().getId(), crossing.metric());
                counts.merge(crossing.metric().getId(), 1, Integer::sum);
            }
        }
        return found.values().stream().sorted(Comparator.comparing(Metric::getLevel)
                .thenComparing(metric -> counts.get(metric.getId()), Comparator.reverseOrder())
                .thenComparing(Metric::getAbbreviation)).toList();
    }

    private @Nullable Metric chosenMetric() {
        return metrics.stream().filter(metric -> metric.getId().equals(filter.metricId())).findFirst().orElse(null);
    }

    private void refreshTexts() {
        final String placeholder = MetroBundle.message("ui.filter.placeholder");
        nameField.getTextEditor().getEmptyText().setText(placeholder);
        nameField.getTextEditor().getAccessibleContext().setAccessibleName(placeholder);
        nameField.getTextEditor().setToolTipText(MetroBundle.message("ui.filter.hint"));
        groupByPackage.setText(MetroBundle.message("summary.group.by-package.action"));
        LiteralText.setToolTip(groupByPackage, MetroBundle.message("summary.group.by-package.hint"));
    }

    private void refreshLinks() {
        severityLink.showChoice(filter.severity(), severityText());
        LiteralText.setToolTip(severityLink, MetroBundle.message("summary.filter.severity.hint"));
        severityLink.setVisible(severities || worstOffered || filter.severity() != SeverityChoice.ALL);
        metricLink.showChoice(filter.metricId(), metricText());
        final Metric metric = chosenMetric();
        LiteralText.setToolTip(metricLink, metric == null ? MetroBundle.message("summary.filter.metric.hint")
                : metric.getDisplayName());
        metricLink.setVisible(metrics.size() > 1 || filter.metricId() != null);
        smellLink.showChoice(filter.smell(), smellText());
        LiteralText.setToolTip(smellLink, MetroBundle.message(smells.isEmpty() && findSmells != null
                ? "summary.filter.smell.find.hint" : "summary.filter.smell.hint"));
        // They were looked for and there are none: it says so, and there is nothing to choose
        smellLink.setEnabled(!smells.isEmpty() || findSmells != null);
        row.revalidate();
        row.repaint();
    }

    private @Nls String severityText() {
        return MetroBundle.message("summary.filter.severity", textOf(filter.severity()));
    }

    private static @Nls String textOf(SeverityChoice choice) {
        return switch (choice) {
            case ALL -> MetroBundle.message("summary.filter.severity.all");
            case ERRORS -> MetroBundle.message("summary.filter.severity.errors");
            case WARNINGS -> MetroBundle.message("summary.filter.severity.warnings");
            case WORST -> MetroBundle.message("summary.filter.severity.worst",
                    NumberTexts.formatCount(HotSpotFilter.WORST_COUNT));
        };
    }

    private @Nls String metricText() {
        final Metric metric = chosenMetric();
        return MetroBundle.message("summary.filter.metric",
                metric == null ? MetroBundle.message("summary.filter.metric.all") : metric.getAbbreviation());
    }

    private @Nls String smellText() {
        final String choice = filter.smell() != null ? SmellTexts.name(filter.smell())
                : MetroBundle.message(!smells.isEmpty() ? "summary.filter.smell.all"
                        : findSmells != null ? "summary.filter.smell.unmeasured" : "summary.filter.smell.none");
        return MetroBundle.message("summary.filter.smell", choice);
    }

    private int countWith(HotSpotFilter other) {
        return other.apply(hotSpots).size();
    }

    private List<Choice<SeverityChoice>> severityChoices() {
        final List<SeverityChoice> offered = new ArrayList<>(List.of(SeverityChoice.ALL));
        if (severities) {
            offered.add(SeverityChoice.ERRORS);
            offered.add(SeverityChoice.WARNINGS);
        }
        if (worstOffered) {
            offered.add(SeverityChoice.WORST);
        }
        return offered.stream().map(choice -> new Choice<>(null, choice, StringUtil.capitalize(textOf(choice)),
                countWith(filter.withSeverity(choice)))).toList();
    }

    private List<Choice<String>> metricChoices() {
        final List<Choice<String>> offered = new ArrayList<>();
        offered.add(new Choice<>(null, null, StringUtil.capitalize(MetroBundle.message("summary.filter.metric.all")),
                countWith(filter.withMetric(null))));
        MetricLevel level = null;
        for (Metric metric : metrics) {
            final String group = metric.getLevel() == level ? null : LevelNames.longName(metric.getLevel());
            level = metric.getLevel();
            offered.add(new Choice<>(group, metric.getId(), MetroBundle.message("summary.filter.metric.item",
                    metric.getDisplayName(), metric.getAbbreviation()),
                    countWith(filter.withMetric(metric.getId()))));
        }
        return offered;
    }

    // Without smells there is nothing to choose
    private List<Choice<DesignSmell>> smellChoices() {
        if (smells.isEmpty()) {
            return List.of();
        }
        final List<Choice<DesignSmell>> offered = new ArrayList<>();
        offered.add(new Choice<>(null, null, StringUtil.capitalize(MetroBundle.message("summary.filter.smell.all")),
                countWith(filter.withSmell(null))));
        for (DesignSmell smell : smells) {
            offered.add(new Choice<>(null, smell, SmellTexts.name(smell), countWith(filter.withSmell(smell))));
        }
        return offered;
    }

    private List<AnAction> itemsWithoutSmells() {
        final Runnable find = findSmells;
        return find == null || !smells.isEmpty() ? List.of() : List.of(DumbAwareAction.create(
                MetroBundle.message("summary.filter.smell.find"), event -> find.run()));
    }

    /// The names of the filters that are on, as the lines that say what hides something list them.
    @NotNull List<String> activeFilters() {
        final List<String> active = new ArrayList<>();
        if (!filter.name().isEmpty()) {
            active.add(MetroBundle.message("ui.rows.filter.name", filter.name()));
        }
        if (filter.severity() != SeverityChoice.ALL) {
            active.add(severityText());
        }
        if (filter.metricId() != null) {
            active.add(metricText());
        }
        if (filter.smell() != null) {
            active.add(smellText());
        }
        return active;
    }

    /// Says how many hot spots are shown, when some are hidden.
    ///
    /// @param text    how many of how many; null when all are shown
    /// @param hidden  how many are not, and what hides them
    void showCount(@Nullable @Nls String text, @NotNull @Nls String hidden) {
        if (text == null) {
            shownCount.showNothingHidden();
        } else {
            shownCount.showHidden(text, List.of(hidden));
        }
        row.revalidate();
    }

    @NotNull SearchTextField nameField() {
        return nameField;
    }

    @NotNull ChoiceLink<SeverityChoice> severityLink() {
        return severityLink;
    }

    @NotNull ChoiceLink<String> metricLink() {
        return metricLink;
    }

    @NotNull ChoiceLink<DesignSmell> smellLink() {
        return smellLink;
    }

    @NotNull JBCheckBox groupByPackageBox() {
        return groupByPackage;
    }

    @NotNull ShownCount shownCount() {
        return shownCount;
    }
}
