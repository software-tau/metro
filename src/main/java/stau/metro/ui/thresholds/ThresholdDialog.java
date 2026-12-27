package stau.metro.ui.thresholds;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.TableUtil;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.update.UiNotifyConnector;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.core.Metric;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.ui.EmptyTexts;
import stau.metro.ui.HeaderAlignment;
import stau.metro.ui.UserHelp;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;

/// Edits the thresholds of the metrics of a profile: a table of the metrics, with their values in the results and a
/// filter by name, and under it the editor of the one selected, with what its thresholds would flag in the results. A
/// button resets every threshold of the profile to those of the catalog. The instances given are edited in place; the
/// caller keeps them only if the dialog is accepted.
public final class ThresholdDialog extends DialogWrapper {

    @NonNls
    private static final String DIMENSION_KEY = "StauMetro.ThresholdDialog";
    private static final int MIN_WIDTH = 720;
    private static final int MAX_WIDTH = 960;
    private static final int HEIGHT = 600;
    private static final int MAX_NAME_WIDTH = 360;

    private final Project project;
    private final String profileName;
    private final List<MetricInstance> metrics;
    private final List<MetricInstance> others;
    private final MetricsResult result;
    private ThresholdTableModel model;
    private ThresholdEditorPanel editor;
    private JBTable table;
    private SearchTextField filter;

    public ThresholdDialog(final Project project, final String profileName, final List<MetricInstance> metrics,
                           final MetricsResult result) {
        this(project, profileName, metrics, result, List.of());
    }

    /// @param metrics the metrics of the table
    /// @param others  the other metrics of the profile, which the table does not show and "Reset All" does reset
    public ThresholdDialog(final Project project, final String profileName, final List<MetricInstance> metrics,
                           final MetricsResult result, final List<MetricInstance> others) {
        super(project, false);
        this.project = project;
        this.profileName = profileName;
        this.metrics = metrics;
        this.others = others;
        this.result = result;
        setTitle(MetroBundle.message("thresholds.for.profile", profileName));
        init();
    }

    /// @return every metric edited here, those of the table first
    public List<MetricInstance> editedMetrics() {
        final List<MetricInstance> all = new ArrayList<>(metrics);
        all.addAll(others);
        return all;
    }

    @Override
    @Nullable
    protected JComponent createCenterPanel() {
        model = new ThresholdTableModel(metrics, result);
        // a change of the editor shows in the thresholds column
        // The preview counts on the whole run, whatever rows the table that opened this dialog shows
        editor = new ThresholdEditorPanel(this::thresholdsChanged, result, getDisposable());
        table = new JBTable(model);
        EmptyTexts.install(table);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                final int row = table.getSelectedRow();
                editor.setMetricInstance(row < 0 ? null : model.getMetricInstance(row), row >= 0);
            }
        });
        filter = new SearchTextField();
        filter.getTextEditor().getAccessibleContext().setAccessibleName(MetroBundle.message("thresholds.filter.accessible"));
        filter.getTextEditor().getEmptyText().setText(MetroBundle.message("thresholds.filter.empty"));
        filter.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull final DocumentEvent event) {
                applyFilter(filter.getText());
            }
        });
        final JPanel list = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        final JPanel top = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        top.add(filter, BorderLayout.CENTER);
        final String levels = levelNote();
        if (levels != null) {
            final JBLabel note = new JBLabel(levels, UIUtil.ComponentStyle.SMALL);
            note.setForeground(UIUtil.getContextHelpForeground());
            top.add(note, BorderLayout.SOUTH);
        }
        list.add(top, BorderLayout.NORTH);
        list.add(ScrollPaneFactory.createScrollPane(table), BorderLayout.CENTER);
        final JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(list, BorderLayout.CENTER);
        panel.add(editor, BorderLayout.SOUTH);
        HeaderAlignment.install(table, ThresholdTableModel::isValueColumn);
        final int width = fitColumns() + JBUI.scale(30);   // the scroll bar and the borders
        panel.setPreferredSize(new Dimension(Math.max(JBUI.scale(MIN_WIDTH), Math.min(JBUI.scale(MAX_WIDTH), width)),
                JBUI.scale(HEIGHT)));
        if (model.getRowCount() > 0) {
            table.setRowSelectionInterval(0, 0);
        }
        return panel;
    }

    // Who looks for a metric of the other levels does not find it, as the table has those of one tab of the results
    @Nullable @Nls String levelNote() {
        final boolean oneLevel = metrics.stream().map(instance -> instance.getMetric().getLevel()).distinct().count() == 1;
        return !oneLevel || others.isEmpty() ? null : MetroBundle.message("thresholds.level",
                LevelNames.tabName(metrics.getFirst().getMetric().getLevel()));
    }

    // The names and the thresholds are read whole: their columns ask for the width of their longest text, and the
    // others for that of their header. The values are not measured: it would look for those of every metric before any
    // is shown
    private int fitColumns() {
        final DefaultTableCellRenderer numbers = new DefaultTableCellRenderer() {
            // Apart from the thresholds, which start where the highest value ends
            @Override
            public Component getTableCellRendererComponent(final JTable shown, final Object value,
                                                           final boolean selected, final boolean focused,
                                                           final int row, final int column) {
                super.getTableCellRendererComponent(shown, value, selected, focused, row, column);
                setBorder(JBUI.Borders.empty(0, 2, 0, 12));
                return this;
            }
        };
        numbers.setHorizontalAlignment(SwingConstants.RIGHT);
        int total = 0;
        for (int index = 0; index < table.getColumnCount(); index++) {
            final TableColumn column = table.getColumnModel().getColumn(index);
            int width = table.getTableHeader().getDefaultRenderer().getTableCellRendererComponent(table,
                    column.getHeaderValue(), false, false, -1, index).getPreferredSize().width;
            for (String text : model.textsToFit(index)) {
                width = Math.max(width, table.getFontMetrics(table.getFont()).stringWidth(text));
            }
            width += JBUI.scale(12);
            column.setPreferredWidth(width);
            if (ThresholdTableModel.isNameColumn(index)) {
                // Without the room for all, the table took it from every column in proportion, and cut the names beside
                // thresholds that nobody has set yet
                column.setMinWidth(Math.min(width, JBUI.scale(MAX_NAME_WIDTH)));
            } else if (ThresholdTableModel.isValueColumn(index)) {
                column.setCellRenderer(numbers);
            }
            total += width;
        }
        return total;
    }

    /// Selects a metric of the table, whose thresholds the editor shows, and scrolls to it. Nothing for a metric the
    /// table does not have.
    public void selectMetric(final Metric metric) {
        for (int row = 0; row < model.getRowCount(); row++) {
            if (model.getMetricInstance(row).getMetric().getId().equals(metric.getId())) {
                table.setRowSelectionInterval(row, row);
                UiNotifyConnector.doWhenFirstShown(table, () -> TableUtil.scrollSelectionToVisible(table));
                return;
            }
        }
    }

    /// Shows only the metrics whose name or abbreviation has the words of `text`. The metric selected stays selected
    /// if it is still shown; otherwise the first one is.
    void applyFilter(final String text) {
        final MetricInstance selected = selectedMetric();
        model.setFilter(text);
        final int row = selected == null ? -1 : model.rowOf(selected);
        if (row >= 0) {
            table.setRowSelectionInterval(row, row);
        } else if (model.getRowCount() > 0) {
            table.setRowSelectionInterval(0, 0);
        } else {
            editor.setMetricInstance(null, false);
        }
    }

    private @Nullable MetricInstance selectedMetric() {
        final int row = table.getSelectedRow();
        return row < 0 ? null : model.getMetricInstance(row);
    }

    @Override
    protected Action @NotNull [] createLeftSideActions() {
        return new Action[]{new AbstractAction(MetroBundle.message("thresholds.reset-all")) {
            @Override
            public void actionPerformed(final ActionEvent event) {
                confirmAndResetAll();
            }
        }};
    }

    /// After asking, makes every threshold of every metric of the profile inherit the catalog again, and the
    /// metrics keep their enabled flag. Cancel in the dialog undoes it, as any other edit.
    ///
    /// @return whether the thresholds were reset
    boolean confirmAndResetAll() {
        final int answer = Messages.showYesNoDialog(project,
                MetroBundle.message("thresholds.reset-all.confirm", profileName),
                MetroBundle.message("thresholds.reset-all.title"),
                MetroBundle.message("thresholds.reset-all.yes"), MetroBundle.message("thresholds.reset-all.no"),
                Messages.getQuestionIcon());
        if (answer != Messages.YES) {
            return false;
        }
        final List<MetricInstance> all = editedMetrics();
        all.forEach(MetricInstance::resetThresholds);
        editor.discardInvalidValues(all);
        editor.refresh();
        thresholdsChanged();
        return true;
    }

    // Rows updated, not the whole table: that would clear the selection
    private void thresholdsChanged() {
        if (model.getRowCount() > 0) {
            model.fireTableRowsUpdated(0, model.getRowCount() - 1);
        }
    }

    @Override
    @Nullable
    protected ValidationInfo doValidate() {
        return editor.validateThresholds();
    }

    @Override
    protected String getDimensionServiceKey() {
        return DIMENSION_KEY;
    }

    @Override
    @NonNls
    protected String getHelpId() {
        return UserHelp.THRESHOLDS;
    }

    @TestOnly
    public void filterBy(final String text) {
        filter.setText(text);
    }

    @TestOnly
    public boolean resetAll() {
        return confirmAndResetAll();
    }

    @TestOnly
    public ThresholdTableModel metricsModel() {
        return model;
    }

    @TestOnly
    public @Nullable MetricInstance shownMetric() {
        return selectedMetric();
    }

    @TestOnly
    JBTable metricsTable() {
        return table;
    }

    @TestOnly
    ThresholdEditorPanel editor() {
        return editor;
    }
}
