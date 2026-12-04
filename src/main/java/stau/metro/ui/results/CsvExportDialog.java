package stau.metro.ui.results;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.export.CsvOptions;
import stau.metro.export.CsvSeparator;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;

/// Asks for the choices of a CSV export: the separator, the byte order mark for Excel and the line of metric
/// identifiers. It starts from the options given, which are the ones of the last export.
final class CsvExportDialog extends DialogWrapper {

    private final ComboBox<CsvSeparator> separatorCombo = new ComboBox<>(CsvSeparator.values());
    private final JBCheckBox bomCheck = new JBCheckBox(MetroBundle.message("export.csv.bom"));
    private final JBCheckBox idsCheck = new JBCheckBox(MetroBundle.message("export.csv.ids"));

    CsvExportDialog(@Nullable Project project, @NotNull CsvOptions initial) {
        super(project, false);
        separatorCombo.setItem(initial.separator());
        bomCheck.setSelected(initial.bom());
        idsCheck.setSelected(initial.metricIds());
        setTitle(MetroBundle.message("export.csv.title"));
        init();
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        separatorCombo.setRenderer(new SimpleListCellRenderer<CsvSeparator>() {
            @Override
            public void customize(@NotNull JList<? extends CsvSeparator> list, CsvSeparator separator, int index,
                                  boolean selected, boolean hasFocus) {
                setText(separator == null ? "" : label(separator));
            }
        });
        return FormBuilder.createFormBuilder()
                .addLabeledComponent(MetroBundle.message("export.csv.separator"), separatorCombo)
                .addComponent(bomCheck)
                .addComponentToRightColumn(note("export.csv.bom.note"))
                .addComponent(idsCheck)
                .addComponentToRightColumn(note("export.csv.ids.note"))
                .getPanel();
    }

    private static JBLabel note(String key) {
        return new JBLabel(MetroBundle.message(key), UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER);
    }

    private static @Nls String label(CsvSeparator separator) {
        return switch (separator) {
            case COMMA -> MetroBundle.message("export.csv.separator.comma");
            case SEMICOLON -> MetroBundle.message("export.csv.separator.semicolon");
            case TAB -> MetroBundle.message("export.csv.separator.tab");
        };
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return separatorCombo;
    }

    CsvOptions options() {
        return new CsvOptions(separatorCombo.getItem(), bomCheck.isSelected(), idsCheck.isSelected());
    }

    @TestOnly
    ComboBox<CsvSeparator> separatorCombo() {
        return separatorCombo;
    }

    @TestOnly
    JBCheckBox bomCheck() {
        return bomCheck;
    }

    @TestOnly
    JBCheckBox idsCheck() {
        return idsCheck;
    }
}
