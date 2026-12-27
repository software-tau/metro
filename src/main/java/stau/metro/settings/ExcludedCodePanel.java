package stau.metro.settings;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TableUtil;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.table.JBTable;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/// The list of code that the project excludes from the metrics ([ExcludedCode]), to edit in the settings: each path
/// with how many Java and Kotlin files it covers, a warning for one that covers none, as after its directory was
/// renamed, and an error for one that is not a path. The files are counted in the background, once the IDE has indexed.
/// In the EDT.
final class ExcludedCodePanel {

    static final int PATH_COLUMN = 0;
    static final int FILES_COLUMN = 1;
    private static final int VISIBLE_ROWS = 5;
    private static final int FILES_WIDTH = 220;

    private final Project project;
    private final Disposable lifetime;
    private final List<String> entries = new ArrayList<>();
    private final EntriesModel model = new EntriesModel();
    private final JBTable table = new JBTable(model);
    private final JComponent component;
    // How many files each entry covers; one that is not here is not counted yet
    private Map<String, Integer> counts = Map.of();
    // The files of the project, once they are found
    private volatile @Nullable List<String> paths = null;

    /// @param lifetime ends with the page: what is being counted then stops
    ExcludedCodePanel(@NotNull Project project, @NotNull Disposable lifetime) {
        this.project = project;
        this.lifetime = lifetime;
        table.setShowGrid(false);
        table.setVisibleRowCount(VISIBLE_ROWS);
        table.getEmptyText().setText(MetroBundle.message("settings.excluded.empty"));
        table.getAccessibleContext().setAccessibleName(MetroBundle.message("settings.excluded"));
        table.getColumnModel().getColumn(FILES_COLUMN).setPreferredWidth(JBUI.scale(FILES_WIDTH));
        table.getColumnModel().getColumn(FILES_COLUMN).setMaxWidth(JBUI.scale(2 * FILES_WIDTH));
        table.getColumnModel().getColumn(FILES_COLUMN).setCellRenderer(new FilesRenderer());
        new DoubleClickListener() {
            @Override
            protected boolean onDoubleClick(@NotNull MouseEvent event) {
                if (!table.isEnabled() || table.rowAtPoint(event.getPoint()) < 0) {
                    return false;
                }
                edit();
                return true;
            }
        }.installOn(table);
        component = ToolbarDecorator.createDecorator(table)
                .setAddAction(button -> add())
                .setEditAction(button -> edit())
                .setRemoveAction(button -> {
                    TableUtil.stopEditing(table);
                    removeSelected();
                })
                .setAddActionName(MetroBundle.message("settings.excluded.add"))
                .setEditActionName(MetroBundle.message("settings.excluded.edit"))
                .setRemoveActionName(MetroBundle.message("settings.excluded.remove"))
                .disableUpDownActions()
                .createPanel();
    }

    @NotNull JComponent getComponent() {
        return component;
    }

    // For tests
    @NotNull JBTable getTable() {
        return table;
    }

    @NotNull ExcludedCode list() {
        return ExcludedCode.of(entries);
    }

    void show(@NotNull ExcludedCode list) {
        entries.clear();
        entries.addAll(list.patterns());
        model.fireTableDataChanged();
        count();
    }

    void setEnabled(boolean enabled) {
        // the buttons of the decorator follow the table
        table.setEnabled(enabled);
    }

    private void add() {
        final ExcludedCodeDialog dialog = new ExcludedCodeDialog(project, table, null);
        if (dialog.showAndGet()) {
            replace(null, dialog.entry());
        }
    }

    private void edit() {
        final int row = table.getSelectedRow();
        if (row < 0) {
            return;
        }
        final String entry = entries.get(row);
        final ExcludedCodeDialog dialog = new ExcludedCodeDialog(project, table, entry);
        if (dialog.showAndGet()) {
            replace(entry, dialog.entry());
        }
    }

    /// Puts an entry in the place of another, and selects it.
    ///
    /// @param before `null` to add one
    void replace(@Nullable String before, @NotNull String entry) {
        final TreeSet<String> changed = new TreeSet<>(entries);
        if (before != null) {
            changed.remove(before);
        }
        changed.add(entry);
        show(ExcludedCode.of(changed));
        final int row = entries.indexOf(entry);
        table.getSelectionModel().setSelectionInterval(row, row);
        TableUtil.scrollSelectionToVisible(table);
    }

    void removeSelected() {
        final int[] rows = table.getSelectedRows();
        if (rows.length == 0) {
            return;
        }
        for (int i = rows.length - 1; i >= 0; i--) {
            entries.remove(rows[i]);
        }
        model.fireTableDataChanged();
        if (!entries.isEmpty()) {
            final int row = Math.min(rows[0], entries.size() - 1);
            table.getSelectionModel().setSelectionInterval(row, row);
        }
    }

    // The list of now, off the EDT: a later one takes the place of the one being counted
    private void count() {
        final ExcludedCode list = list();
        if (list.isEmpty()) {
            return;
        }
        ReadAction.nonBlocking(() -> countsOf(list)).inSmartMode(project).expireWith(lifetime).coalesceBy(this)
                .finishOnUiThread(ModalityState.any(), found -> {
                    counts = found;
                    // the selection stays
                    model.fireTableRowsUpdated(0, Math.max(0, entries.size() - 1));
                })
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    private Map<String, Integer> countsOf(ExcludedCode list) {
        List<String> all = paths;
        if (all == null) {
            all = ProjectCode.paths(project);
            paths = all;
        }
        final Map<String, Integer> found = new HashMap<>();
        for (String entry : list.patterns()) {
            final ExcludedCode alone = ExcludedCode.of(List.of(entry));
            found.put(entry, (int) all.stream().filter(alone::covers).count());
        }
        return found;
    }

    private final class EntriesModel extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return MetroBundle.message(column == PATH_COLUMN ? "settings.excluded.path.column"
                    : "settings.excluded.files.column");
        }

        @Override
        public Object getValueAt(int row, int column) {
            final String entry = entries.get(row);
            if (column == PATH_COLUMN) {
                return entry;
            }
            final String problem = ExcludedCode.problemOf(entry);
            if (problem != null) {
                return problem;
            }
            final Integer count = counts.get(entry);
            return count == null ? MetroBundle.message("settings.excluded.counting")
                    : count == 0 ? MetroBundle.message("settings.excluded.no-files") : NumberTexts.formatCount(count);
        }
    }

    // The count, or what is wrong with the entry, with an icon and, as the text may not fit, in the tooltip
    private final class FilesRenderer extends ColoredTableCellRenderer {

        @Override
        protected void customizeCellRenderer(@NotNull JTable shown, @Nullable Object value, boolean selected,
                                             boolean hasFocus, int row, int column) {
            final String entry = entries.get(shown.convertRowIndexToModel(row));
            final String text = String.valueOf(value);
            final boolean wrong = ExcludedCode.problemOf(entry) != null;
            final boolean none = !wrong && Integer.valueOf(0).equals(counts.get(entry));
            setIcon(wrong ? AllIcons.General.Error : none ? AllIcons.General.Warning : null);
            setToolTipText(wrong ? text : none ? MetroBundle.message("settings.excluded.no-files.hint") : null);
            append(text, wrong ? SimpleTextAttributes.ERROR_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
        }
    }
}
