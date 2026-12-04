package stau.metro.ui.thresholds;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import javax.swing.*;
import java.awt.*;
import java.util.List;

/// Edits the thresholds of the metrics of a profile: a table of the metrics, with their values in the results, and
/// under it the editor of the one selected. The instances given are edited in place; the caller keeps them only if the
/// dialog is accepted.
public final class ThresholdDialog extends DialogWrapper {

    @NonNls
    private static final String DIMENSION_KEY = "StauMetro.ThresholdDialog";

    private final List<MetricInstance> metrics;
    private final MetricsResult result;
    private ThresholdTableModel model;
    private ThresholdEditorPanel editor;

    public ThresholdDialog(final Project project, final String profileName, final List<MetricInstance> metrics,
                           final MetricsResult result) {
        super(project, false);
        this.metrics = metrics;
        this.result = result;
        setTitle(MetroBundle.message("thresholds.for.profile", profileName));
        init();
    }

    @Override
    @Nullable
    protected JComponent createCenterPanel() {
        model = new ThresholdTableModel(metrics, result);
        // a change of the editor shows in the thresholds column
        editor = new ThresholdEditorPanel(this::thresholdsChanged);
        final JBTable table = new JBTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                final int row = table.getSelectedRow();
                editor.setMetricInstance(row < 0 ? null : model.getMetricInstance(row), row >= 0);
            }
        });
        final JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(ScrollPaneFactory.createScrollPane(table), BorderLayout.CENTER);
        panel.add(editor, BorderLayout.SOUTH);
        panel.setPreferredSize(JBUI.size(720, 360));
        if (model.getRowCount() > 0) {
            table.setRowSelectionInterval(0, 0);
        }
        return panel;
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

    @TestOnly
    public ThresholdTableModel metricsModel() {
        return model;
    }

    @TestOnly
    ThresholdEditorPanel editor() {
        return editor;
    }
}
