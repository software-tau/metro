package stau.metro.ui.charts;

import com.intellij.CommonBundle;
import com.intellij.ide.ui.LafManagerListener;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.ui.CollectionComboBoxModel;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.AddedExtension;
import stau.metro.ui.ExportedFiles;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartSource;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Non-modal dialog with one tab per question about one metric, and a selector to switch to another metric of the
 * table without closing it. It shows the results the table had when it opened; each tab is built the first time it
 * is selected, and the built ones are rebuilt when the IDE theme changes.
 */
public final class ChartsDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(ChartsDialog.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final Project project;
    private final ChartSource source;
    private final Predicate<String> navigator;
    private final Function<String, @Nullable SmartPsiElementPointer<?>> pointers;
    private final LocalTime taken;
    private final Map<Metric, List<ChartTab>> tabsByMetric = new HashMap<>();
    /** Content scope of each tab, or null while the tab has not been built. */
    private final List<Disposable> contents = new ArrayList<>();
    private final List<JPanel> holders = new ArrayList<>();
    private final JBTabbedPane tabbedPane = new JBTabbedPane();
    private final JBLabel context = new JBLabel();
    private final ComboBox<Metric> metricSelector;
    private final JBCheckBox logScale = new JBCheckBox(MetroBundle.message("charts.scale.log"));
    private final Action exportAction = new DialogWrapperAction(MetroBundle.message("charts.export.action")) {
        @Override
        protected void doAction(ActionEvent e) {
            exportChart();
        }
    };
    private @Nullable MapSpans mapSpans;
    private Metric metric;
    private ChartData data;
    private List<ChartTab> tabs;
    // while the tabs are replaced by those of another metric, the tab pane changes without the dialog following it
    private boolean switching;

    public ChartsDialog(@NotNull Project project, @NotNull ChartData data, @NotNull Predicate<String> navigator,
                        @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers) {
        this(project, data, navigator, pointers, LocalTime.now());
    }

    /**
     * @param pointers what finds the code of an element, for the map
     * @param taken    when the data were taken, which the title says: the dialog does not follow later updates
     */
    public ChartsDialog(@NotNull Project project, @NotNull ChartData data, @NotNull Predicate<String> navigator,
                        @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers,
                        @NotNull LocalTime taken) {
        this(project, ChartSource.of(data), navigator, pointers, taken);
    }

    public ChartsDialog(@NotNull Project project, @NotNull ChartSource source, @NotNull Predicate<String> navigator,
                        @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers) {
        this(project, source, navigator, pointers, LocalTime.now());
    }

    /**
     * @param source   the metrics of the table the user can switch between, starting with the initial one
     * @param pointers what finds the code of an element, for the map
     * @param taken    when the data were taken, which the title says: the dialog does not follow later updates
     */
    public ChartsDialog(@NotNull Project project, @NotNull ChartSource source, @NotNull Predicate<String> navigator,
                        @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers,
                        @NotNull LocalTime taken) {
        super(project, true, IdeModalityType.MODELESS);
        this.project = project;
        this.source = source;
        this.navigator = navigator;
        this.pointers = pointers;
        this.taken = taken;
        metric = source.initial();
        data = source.data(metric);
        tabs = tabsOf(metric, data);
        metricSelector = new ComboBox<>(new CollectionComboBoxModel<>(source.metrics(), metric));
        updateTitle();
        setOKButtonText(CommonBundle.getCloseButtonText());
        init();
        ApplicationManager.getApplication().getMessageBus().connect(getDisposable())
                .subscribe(LafManagerListener.TOPIC, lookAndFeel -> rebuild());
    }

    // The tabs of a metric are made once: the map keeps what it counted and a tab its bars
    private List<ChartTab> tabsOf(Metric forMetric, ChartData forData) {
        return tabsByMetric.computeIfAbsent(forMetric, key -> createTabs(forData));
    }

    private List<ChartTab> createTabs(ChartData forData) {
        final List<ChartTab> created = new ArrayList<>(5);
        for (ChartKind kind : ChartKind.available(forData.metric(), forData.hasSnapshot())) {
            created.add(switch (kind) {
                case DISTRIBUTION -> new DistributionTab(forData);
                case CUMULATIVE -> new CumulativeTab(forData);
                case CONCENTRATION -> new ConcentrationTab(forData, navigator);
                case CHANGES -> new ChangesTab(forData, navigator);
                case MAP -> mapTab(forData);
            });
        }
        return List.copyOf(created);
    }

    private MapTab mapTab(ChartData forData) {
        final MapTab map = new MapTab(forData, navigator, mapSpans(forData));
        map.setWhenCounted(this::updateExportAction);
        return map;
    }

    // The elements and their code are the same for every metric of the table: the map counts the lines once
    private MapSpans mapSpans(ChartData forData) {
        if (mapSpans == null) {
            mapSpans = new MapSpans(forData.elements().stream().map(element -> element.name()).toList(), pointers);
        }
        return mapSpans;
    }

    private void updateTitle() {
        setTitle(MetroBundle.message("charts.dialog.title", data.metric().getDisplayName(),
                LevelNames.shortName(data.metric().getLevel()), TIME.format(taken)));
    }

    private String createContextLine() {
        final String total = NumberTexts.formatCount(data.elements().size());
        final int missing = data.missingCount();
        final String line = missing == 0
                ? MetroBundle.message("charts.context", total)
                : MetroBundle.message("charts.context.missing", total, NumberTexts.formatCount(missing));
        return data.outOfScale() == 0
                ? line
                : MetroBundle.message("charts.context.out.of.scale", line,
                NumberTexts.formatCount(data.outOfScale()));
    }

    @Override
    protected JComponent createCenterPanel() {
        fillTabs(null);
        tabbedPane.addChangeListener(e -> {
            if (!switching) {
                buildSelected();
                updateExportAction();
                updateScaleControl();
            }
        });
        updateExportAction();
        logScale.addActionListener(e -> rebuildScaled());
        updateScaleControl();
        context.setText(createContextLine());
        context.setForeground(UIUtil.getContextHelpForeground());
        context.setBorder(JBUI.Borders.emptyTop(4));
        metricSelector.setRenderer(new SimpleListCellRenderer<>() {
            @Override
            public void customize(@NotNull JList<? extends Metric> list, Metric value, int index, boolean selected,
                                  boolean hasFocus) {
                setText(value == null ? "" : ChartTexts.axisTitle(value));
            }
        });
        metricSelector.addActionListener(e -> {
            if (metricSelector.getSelectedItem() instanceof Metric selected && !selected.equals(metric)) {
                showMetric(selected);
            }
        });
        final JBLabel selectorLabel = new JBLabel(MetroBundle.message("charts.metric.label"));
        selectorLabel.setLabelFor(metricSelector);
        selectorLabel.setBorder(JBUI.Borders.emptyRight(6));
        final JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        // with one metric there is nothing to switch to
        if (source.metrics().size() > 1) {
            controls.add(selectorLabel);
            controls.add(metricSelector);
            logScale.setBorder(JBUI.Borders.emptyLeft(16));
        }
        controls.add(logScale);
        controls.setBorder(JBUI.Borders.emptyBottom(4));
        final JPanel panel = new JPanel(new BorderLayout());
        panel.add(controls, BorderLayout.NORTH);
        panel.add(tabbedPane, BorderLayout.CENTER);
        panel.add(context, BorderLayout.SOUTH);
        panel.setPreferredSize(JBUI.size(760, 520));
        return panel;
    }

    /**
     * Puts the tabs of the current metric in the tab pane and selects the tab of a kind, or the one a metric opens
     * on. Only the selected one is built now; the others are built when selected.
     */
    private void fillTabs(@Nullable ChartKind selectedKind) {
        switching = true;
        try {
            for (Disposable content : contents) {
                if (content != null) {
                    Disposer.dispose(content);
                }
            }
            contents.clear();
            holders.clear();
            tabbedPane.removeAll();
            for (ChartTab tab : tabs) {
                final JPanel holder = new JPanel(new BorderLayout());
                holders.add(holder);
                contents.add(null);
                tabbedPane.addTab(tab.kind().title(), holder);
            }
            final List<ChartKind> kinds = tabs.stream().map(ChartTab::kind).toList();
            tabbedPane.setSelectedIndex(kinds.indexOf(selectedKind != null && kinds.contains(selectedKind)
                    ? selectedKind : ChartKind.initial(kinds)));
            buildSelected();
        } finally {
            switching = false;
        }
    }

    // Shows the charts of another metric of the table, on the tab the user was looking at when it has one
    private void showMetric(@NotNull Metric newMetric) {
        final ChartTab previous = selectedChartTab();
        metric = newMetric;
        data = source.data(newMetric);
        tabs = tabsOf(newMetric, data);
        fillTabs(previous == null ? null : previous.kind());
        context.setText(createContextLine());
        updateTitle();
        updateExportAction();
        updateScaleControl();
    }

    private Disposable newTabContent() {
        return Disposer.newDisposable(getDisposable(), "Stau Metro chart tab");
    }

    /** Builds the selected tab the first time it is selected; later selections reuse it. */
    private void buildSelected() {
        final int index = tabbedPane.getSelectedIndex();
        if (index >= 0 && contents.get(index) == null) {
            build(index);
        }
    }

    private void build(int index) {
        final Disposable content = newTabContent();
        contents.set(index, content);
        final JPanel holder = holders.get(index);
        holder.removeAll();
        holder.add(tabs.get(index).build(content, scale()), BorderLayout.CENTER);
        holder.revalidate();
        holder.repaint();
    }

    /** Drops the tabs built so far; the selected one is built again now and the others when selected. */
    private void rebuild() {
        for (int i = 0; i < tabs.size(); i++) {
            final Disposable content = contents.set(i, null);
            if (content != null) {
                Disposer.dispose(content);
                holders.get(i).removeAll();
            }
        }
        buildSelected();
        updateExportAction();
    }

    /**
     * @return the scale of the value axis: logarithmic when the user asked for it and the values allow it
     */
    private @NotNull ValueScale scale() {
        return ValueScale.of(logScale.isSelected(), data);
    }

    // Only the tabs with a value axis change with the scale; the others, the map above all, keep what they counted
    private void rebuildScaled() {
        for (int i = 0; i < tabs.size(); i++) {
            final Disposable content = contents.get(i);
            if (tabs.get(i).usesValueScale() && content != null) {
                contents.set(i, null);
                Disposer.dispose(content);
                holders.get(i).removeAll();
            }
        }
        buildSelected();
        updateExportAction();
    }

    /**
     * The scale applies to the tabs with a value axis, and to values that are not negative and not a ratio.
     */
    private void updateScaleControl() {
        final ChartTab tab = selectedChartTab();
        final boolean applicable = ValueScale.applicable(data);
        logScale.setEnabled(applicable && tab != null && tab.usesValueScale());
        logScale.setToolTipText(MetroBundle.message(applicable
                ? "charts.scale.log.hint" : "charts.scale.log.unavailable"));
    }

    @NotNull
    @Override
    public Action[] createActions() {
        return new Action[]{getOKAction()};
    }

    @Override
    protected Action @NotNull [] createLeftSideActions() {
        exportAction.putValue(Action.SHORT_DESCRIPTION, MetroBundle.message("charts.export.hint"));
        return new Action[]{exportAction};
    }

    private @Nullable ChartTab selectedChartTab() {
        final int index = tabbedPane.getSelectedIndex();
        return index < 0 || index >= tabs.size() ? null : tabs.get(index);
    }

    private void updateExportAction() {
        final ChartTab tab = selectedChartTab();
        exportAction.setEnabled(tab != null && tab.exportable());
    }

    /**
     * Writes the chart of the selected tab, as it is shown, to a PNG or SVG file that the user chooses.
     */
    private void exportChart() {
        final ChartTab tab = selectedChartTab();
        final ChartExport export = tab == null ? null : tab.export(scale());
        if (export == null) {
            Messages.showInfoMessage(getContentPanel(), MetroBundle.message("charts.export.not.ready"),
                    MetroBundle.message("charts.export.title"));
            return;
        }
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(MetroBundle.message("charts.export.title"),
                MetroBundle.message("charts.export.hint"));
        descriptor.withExtensionFilter(MetroBundle.message("charts.export.files"),
                ChartExport.Format.PNG.extension(), ChartExport.Format.SVG.extension());
        final VirtualFileWrapper target = FileChooserFactory.getInstance()
                .createSaveFileDialog(descriptor, getContentPanel()).save(startDirectory(), defaultFileName(tab));
        if (target == null) {
            return;
        }
        final String chosen = target.getFile().getAbsolutePath();
        final String fileName = ChartExport.Format.withExtension(chosen);
        if (AddedExtension.replacesAnotherFile(chosen, fileName) && Messages.showYesNoDialog(getContentPanel(),
                MetroBundle.message("ui.export.replace", fileName), MetroBundle.message("ui.export.replace.title"),
                Messages.getWarningIcon()) != Messages.YES) {
            return;
        }
        // What needs Swing is done here; encoding and writing are left to the background
        final ChartExport.Ready ready;
        try {
            ready = export.prepare(ChartExport.Format.of(fileName));
        } catch (IOException e) {
            showExportFailure(getContentPanel(), Path.of(fileName), e);
            return;
        }
        writeInBackground(project, getContentPanel(), ready, Path.of(fileName));
    }

    /// Writes the chart and tells the VFS about the file, as the background task of the export does
    static void writeAndRefresh(@NotNull ChartExport.Ready ready, @NotNull Path file) throws IOException {
        ready.writeTo(file);
        ExportedFiles.refresh(file);
    }

    /**
     * Encodes and writes the chart in a background task, so that a large map or a PNG at twice the size does not
     * freeze the IDE, then refreshes the file in the VFS so that the Project view shows it. A failure is shown as a
     * dialog. The task cannot be cancelled: cancelling would drop that dialog and leave a half written export.
     */
    static void writeInBackground(@NotNull Project project, @NotNull JComponent parent,
                                  @NotNull ChartExport.Ready ready, @NotNull Path file) {
        new Task.Backgroundable(project, MetroBundle.message("charts.export.progress"), false) {
            private IOException failure = null;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    writeAndRefresh(ready, file);
                } catch (IOException e) {
                    failure = e;
                }
            }

            @Override
            public void onSuccess() {
                if (failure != null) {
                    showExportFailure(parent, file, failure);
                }
            }
        }.queue();
    }

    private static void showExportFailure(@NotNull JComponent parent, @NotNull Path file,
                                          @NotNull IOException failure) {
        LOG.warn("Stau Metro could not export the chart to " + file, failure);
        Messages.showErrorDialog(parent, MetroBundle.message("charts.export.failed", file,
                Objects.toString(failure.getMessage(), failure.toString())),
                MetroBundle.message("charts.export.title"));
    }

    // The directory of the project, where the save dialog of Export Results opens too; the dialog decides without it
    private @Nullable Path startDirectory() {
        final String basePath = project.getBasePath();
        return basePath == null ? null : Path.of(basePath);
    }

    /**
     * @return what the file is called until the user says otherwise: the abbreviation of the metric and the tab
     */
    static @NotNull String defaultFileName(@NotNull ChartData data, @NotNull ChartKind kind) {
        final String name = data.metric().getAbbreviation() + '-' + kind.name().toLowerCase(Locale.ROOT);
        return name.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_|_(?=-)", "");
    }

    private @NotNull String defaultFileName(@NotNull ChartTab tab) {
        return defaultFileName(data, tab.kind());
    }

    @Override
    @NonNls
    protected String getDimensionServiceKey() {
        return "StauMetro.ChartsDialog";
    }

    @NotNull List<String> tabTitles() {
        final List<String> titles = new ArrayList<>(tabbedPane.getTabCount());
        for (int i = 0; i < tabbedPane.getTabCount(); i++) {
            titles.add(tabbedPane.getTitleAt(i));
        }
        return titles;
    }

    /// @return the metric whose charts the dialog shows
    @NotNull Metric currentMetric() {
        return metric;
    }

    /// @return the metrics the selector offers, in its order
    @NotNull List<Metric> selectableMetrics() {
        final List<Metric> metrics = new ArrayList<>(metricSelector.getItemCount());
        for (int i = 0; i < metricSelector.getItemCount(); i++) {
            metrics.add(metricSelector.getItemAt(i));
        }
        return metrics;
    }

    /// Chooses a metric in the selector, as the user does
    void selectMetric(@NotNull Metric chosen) {
        metricSelector.setSelectedItem(chosen);
    }

    boolean isSelectorShown() {
        return metricSelector.getParent() != null;
    }

    boolean isLogScale() {
        return scale().isLog();
    }

    /// Asks for the logarithmic scale as a click on its check box does
    void setLogScale(boolean selected) {
        logScale.setSelected(selected);
        rebuildScaled();
    }

    boolean canChooseScale() {
        return logScale.isEnabled();
    }

    boolean canExport() {
        return exportAction.isEnabled();
    }

    void selectTab(int index) {
        tabbedPane.setSelectedIndex(index);
    }

    int selectedTab() {
        return tabbedPane.getSelectedIndex();
    }

    @NotNull String contextLine() {
        return createContextLine();
    }

    /** The built content of a tab; fails if the tab has not been built yet. */
    @NotNull JComponent tabContent(int index) {
        return (JComponent) holders.get(index).getComponent(0);
    }

    boolean isBuilt(int index) {
        return contents.get(index) != null;
    }

    void select(int index) {
        tabbedPane.setSelectedIndex(index);
    }
}
