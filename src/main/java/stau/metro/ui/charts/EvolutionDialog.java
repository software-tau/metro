package stau.metro.ui.charts;

import com.intellij.CommonBundle;
import com.intellij.ide.ui.LafManagerListener;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.CollectionComboBoxModel;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.results.EvolutionData;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.List;

/**
 * Non-modal dialog with the evolution of a column over the runs of the history with the same scope and profile: one
 * series at a time, chosen in a selector when there are several (a total and a mean are of different sizes), and the
 * change from the first run to the last. Built again when the IDE theme changes.
 */
public final class EvolutionDialog extends DialogWrapper {

    private final Project project;
    private final EvolutionData data;
    private final List<EvolutionData.Series> series;
    private final ComboBox<EvolutionData.Series> selector;
    private final JPanel holder = new JPanel(new BorderLayout());
    private final JPanel summary = new JPanel();
    private final Action exportAction = new DialogWrapperAction(MetroBundle.message("charts.export.action")) {
        @Override
        protected void doAction(ActionEvent e) {
            exportChart();
        }
    };
    private @Nullable Disposable content;

    public EvolutionDialog(@NotNull Project project, @NotNull EvolutionData data) {
        super(project, true, IdeModalityType.MODELESS);
        this.project = project;
        this.data = data;
        series = data.series();
        selector = new ComboBox<>(new CollectionComboBoxModel<>(series, series.isEmpty() ? null : series.get(0)));
        setTitle(MetroBundle.message("evolution.dialog.title", data.metric().getDisplayName(),
                LevelNames.shortName(data.metric().getLevel())));
        setOKButtonText(CommonBundle.getCloseButtonText());
        init();
        ApplicationManager.getApplication().getMessageBus().connect(getDisposable())
                .subscribe(LafManagerListener.TOPIC, lookAndFeel -> build());
    }

    @Override
    protected JComponent createCenterPanel() {
        selector.setRenderer(new SimpleListCellRenderer<>() {
            @Override
            public void customize(@NotNull JList<? extends EvolutionData.Series> list, EvolutionData.Series value,
                                  int index, boolean selected, boolean hasFocus) {
                setText(value == null ? "" : EvolutionSpec.seriesTitle(data, value));
            }
        });
        selector.addActionListener(e -> build());
        final JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        // with one series there is nothing to choose
        if (series.size() > 1) {
            final JBLabel label = new JBLabel(MetroBundle.message("evolution.series.label"));
            label.setLabelFor(selector);
            label.setBorder(JBUI.Borders.emptyRight(6));
            controls.add(label);
            controls.add(selector);
        }
        controls.setBorder(JBUI.Borders.emptyBottom(4));
        summary.setLayout(new BoxLayout(summary, BoxLayout.Y_AXIS));
        summary.setBorder(JBUI.Borders.emptyTop(4));
        build();
        final JPanel panel = new JPanel(new BorderLayout());
        panel.add(controls, BorderLayout.NORTH);
        panel.add(holder, BorderLayout.CENTER);
        panel.add(summary, BorderLayout.SOUTH);
        panel.setPreferredSize(JBUI.size(720, 460));
        return panel;
    }

    /**
     * @return the series shown; null when the column has no value in any run
     */
    @Nullable EvolutionData.Series selectedSeries() {
        return selector.getSelectedItem() instanceof EvolutionData.Series selected ? selected : null;
    }

    @NotNull JPanel chartHolder() {
        return holder;
    }

    @NotNull List<String> summaryLines() {
        final EvolutionData.Series selected = selectedSeries();
        return selected == null ? List.of() : EvolutionSpec.summary(data, selected);
    }

    // Draws the series selected, replacing what was drawn
    private void build() {
        if (content != null) {
            Disposer.dispose(content);
        }
        final Disposable newContent = Disposer.newDisposable(getDisposable(), "Stau Metro evolution chart");
        content = newContent;
        holder.removeAll();
        summary.removeAll();
        final EvolutionData.Series selected = selectedSeries();
        final boolean drawn = selected != null && EvolutionSpec.hasValues(data, selected);
        exportAction.setEnabled(drawn);
        if (!drawn) {
            holder.add(ChartTab.message(MetroBundle.message("evolution.empty")), BorderLayout.CENTER);
        } else {
            holder.add(PlotRenderer.render(EvolutionSpec.build(data, selected), newContent), BorderLayout.CENTER);
            for (String line : summaryLines()) {
                final JBLabel label = new JBLabel(line);
                label.setForeground(UIUtil.getContextHelpForeground());
                summary.add(label);
            }
        }
        holder.revalidate();
        holder.repaint();
        summary.revalidate();
        summary.repaint();
    }

    @NotNull
    @Override
    public Action[] createActions() {
        return new Action[]{getOKAction()};
    }

    @Override
    protected Action @NotNull [] createLeftSideActions() {
        exportAction.putValue(Action.SHORT_DESCRIPTION, MetroBundle.message("evolution.export.hint"));
        return new Action[]{exportAction};
    }

    // Writes the chart of the series shown to a PNG or SVG file that the user chooses
    private void exportChart() {
        final ChartExport export = export();
        if (export != null) {
            ChartFiles.export(project, getContentPanel(), export, MetroBundle.message("evolution.export.hint"),
                    ChartFiles.defaultFileName(data.metric(), "evolution"));
        }
    }

    /**
     * @return the chart of the series shown, to write it to a file; null when it has no values
     */
    @Nullable ChartExport export() {
        final EvolutionData.Series selected = selectedSeries();
        return selected == null || !EvolutionSpec.hasValues(data, selected) ? null
                : ChartExport.plot(EvolutionSpec.build(data, selected));
    }

    @NotNull Action exportAction() {
        return exportAction;
    }

    @Override
    @NonNls
    protected String getDimensionServiceKey() {
        return "StauMetro.EvolutionDialog";
    }
}
