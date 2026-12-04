package stau.metro.ui.results;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.export.CsvOptions;
import stau.metro.export.CsvSeparator;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import java.util.EnumMap;
import java.util.Map;

/// Asks for the choices of an export, once the file is chosen: what to write (everything, only the rows the tables
/// show, or only the Summary), which every format offers, and, for a CSV file, the separator, the byte order mark for
/// Excel and the line of metric identifiers. The CSV options start from the ones given, which are those of the last
/// export; the content always starts as everything.
final class ExportDialog extends DialogWrapper {

    private final ExportFormat format;
    private final Map<ExportContent, JBRadioButton> contentButtons = new EnumMap<>(ExportContent.class);
    private final ComboBox<CsvSeparator> separatorCombo = new ComboBox<>(CsvSeparator.values());
    private final JBCheckBox bomCheck = new JBCheckBox(MetroBundle.message("export.csv.bom"));
    private final JBCheckBox idsCheck = new JBCheckBox(MetroBundle.message("export.csv.ids"));
    private JComponent panel;

    /// @param format the format of the file, which says whether the CSV options are asked
    /// @param initial the CSV options to start from; they are shown only for a CSV file
    ExportDialog(@Nullable Project project, @NotNull ExportFormat format, @NotNull CsvOptions initial) {
        super(project, false);
        this.format = format;
        final ButtonGroup group = new ButtonGroup();
        for (ExportContent content : ExportContent.values()) {
            final JBRadioButton button = new JBRadioButton(label(content), content == ExportContent.ALL);
            button.addActionListener(event -> contentChanged());
            group.add(button);
            contentButtons.put(content, button);
        }
        separatorCombo.setItem(initial.separator());
        bomCheck.setSelected(initial.bom());
        idsCheck.setSelected(initial.metricIds());
        setTitle(MetroBundle.message("export.title", format.name()));
        init();
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        final FormBuilder form = FormBuilder.createFormBuilder();
        for (ExportContent content : ExportContent.values()) {
            form.addComponent(contentButtons.get(content)).addComponentToRightColumn(note(noteKey(content)));
        }
        if (format == ExportFormat.CSV) {
            separatorCombo.setRenderer(new SimpleListCellRenderer<CsvSeparator>() {
                @Override
                public void customize(@NotNull JList<? extends CsvSeparator> list, CsvSeparator separator, int index,
                                      boolean selected, boolean hasFocus) {
                    setText(separator == null ? "" : label(separator));
                }
            });
            form.addVerticalGap(UIUtil.DEFAULT_VGAP * 2)
                    .addLabeledComponent(MetroBundle.message("export.csv.separator"), separatorCombo)
                    .addComponent(bomCheck)
                    .addComponentToRightColumn(note("export.csv.bom.note"))
                    .addComponent(idsCheck)
                    .addComponentToRightColumn(note("export.csv.ids.note"));
        }
        panel = form.getPanel();
        return panel;
    }

    private static JBLabel note(String key) {
        return new JBLabel(MetroBundle.message(key), UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER);
    }

    // The Summary has no table, so there is no line of identifiers to add under a header
    private void contentChanged() {
        idsCheck.setEnabled(content() != ExportContent.SUMMARY);
    }

    private static @Nls String label(ExportContent content) {
        return switch (content) {
            case ALL -> MetroBundle.message("export.content.all");
            case SHOWN_ROWS -> MetroBundle.message("export.content.shown-rows");
            case SUMMARY -> MetroBundle.message("export.content.summary");
        };
    }

    // The tables only for CSV and XML, which have no place for the Summary next to them, and the Summary too for the others
    private String noteKey(ExportContent content) {
        return switch (content) {
            case ALL -> format == ExportFormat.CSV || format == ExportFormat.XML
                    ? "export.content.all.note.tables" : "export.content.all.note.summary";
            case SHOWN_ROWS -> "export.content.shown-rows.note";
            case SUMMARY -> "export.content.summary.note";
        };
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
        return contentButtons.get(content());
    }

    /// What the user chose to write.
    @NotNull ExportContent content() {
        for (Map.Entry<ExportContent, JBRadioButton> entry : contentButtons.entrySet()) {
            if (entry.getValue().isSelected()) {
                return entry.getKey();
            }
        }
        return ExportContent.ALL;
    }

    CsvOptions options() {
        return new CsvOptions(separatorCombo.getItem(), bomCheck.isSelected(), idsCheck.isSelected());
    }

    @TestOnly
    JComponent panel() {
        return panel;
    }

    @TestOnly
    JBRadioButton contentButton(@NotNull ExportContent content) {
        return contentButtons.get(content);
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
