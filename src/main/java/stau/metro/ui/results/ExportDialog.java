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
import java.util.List;
import java.util.Map;

/// Asks for the choices of an export, once the file is chosen: what to write (everything, only the rows the tables
/// show, or only the Summary), which every format of the results offers, and, for a CSV file, the separator, the byte
/// order mark for Excel and the line of metric identifiers. For a JSON file it first asks which JSON to write: the
/// results (Stau Metro JSON), or the hot spots as SonarQube external issues or as a GitLab Code Quality report. The
/// formats of issues (SARIF, SonarQube and GitLab) write the hot spots only, so the content is not asked for them, and a
/// note says what they have. The CSV options start from the ones given, which are those of the last export; the content
/// always starts as everything.
final class ExportDialog extends DialogWrapper {

    // The layouts of a JSON file
    private static final List<ExportFormat> JSON_LAYOUTS = List.of(ExportFormat.JSON, ExportFormat.SONAR,
            ExportFormat.CODE_QUALITY);

    private final ExportFormat format;
    private final Map<ExportFormat, JBRadioButton> layoutButtons = new EnumMap<>(ExportFormat.class);
    private final Map<ExportContent, JBRadioButton> contentButtons = new EnumMap<>(ExportContent.class);
    private final JBLabel issuesNote = note("export.issues.note");
    private final ComboBox<CsvSeparator> separatorCombo = new ComboBox<>(CsvSeparator.values());
    private final JBCheckBox bomCheck = new JBCheckBox(MetroBundle.message("export.csv.bom"));
    private final JBCheckBox idsCheck = new JBCheckBox(MetroBundle.message("export.csv.ids"));
    private JComponent panel;

    /// @param format the format of the file, which says whether the CSV options are asked; for a JSON file, the layout
    ///               to start from
    /// @param initial the CSV options to start from; they are shown only for a CSV file
    ExportDialog(@Nullable Project project, @NotNull ExportFormat format, @NotNull CsvOptions initial) {
        super(project, false);
        this.format = format;
        if (format.isJson()) {
            final ButtonGroup layouts = new ButtonGroup();
            for (ExportFormat layout : JSON_LAYOUTS) {
                final JBRadioButton button = new JBRadioButton(layoutLabel(layout), layout == format);
                button.addActionListener(event -> formatChanged());
                layouts.add(button);
                layoutButtons.put(layout, button);
            }
        }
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
        setTitle(MetroBundle.message("export.title", format.fileType()));
        init();
        formatChanged();
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        final FormBuilder form = FormBuilder.createFormBuilder();
        if (format.isJson()) {
            form.addComponent(new JBLabel(MetroBundle.message("export.json.layout")));
            for (ExportFormat layout : JSON_LAYOUTS) {
                form.addComponent(layoutButtons.get(layout)).addComponentToRightColumn(note(layoutNoteKey(layout)));
            }
            form.addVerticalGap(UIUtil.DEFAULT_VGAP * 2);
        }
        for (ExportContent content : ExportContent.values()) {
            form.addComponent(contentButtons.get(content)).addComponentToRightColumn(note(noteKey(content)));
        }
        if (format.isJson() || format.isIssues()) {
            form.addVerticalGap(UIUtil.DEFAULT_VGAP).addComponent(issuesNote);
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

    // The issues have no content to choose: the hot spots, which the note describes
    private void formatChanged() {
        final boolean issues = format().isIssues();
        for (JBRadioButton button : contentButtons.values()) {
            button.setEnabled(!issues);
        }
        issuesNote.setVisible(issues);
    }

    private static @Nls String layoutLabel(ExportFormat layout) {
        return switch (layout) {
            case SONAR -> MetroBundle.message("export.json.layout.sonar");
            case CODE_QUALITY -> MetroBundle.message("export.json.layout.codequality");
            default -> MetroBundle.message("export.json.layout.results");
        };
    }

    private static String layoutNoteKey(ExportFormat layout) {
        return switch (layout) {
            case SONAR -> "export.json.layout.sonar.note";
            case CODE_QUALITY -> "export.json.layout.codequality.note";
            default -> "export.json.layout.results.note";
        };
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
        if (format.isJson()) {
            return layoutButtons.get(format());
        }
        return format.isIssues() ? null : contentButtons.get(content());
    }

    /// The format to write: the one of the file, or the JSON layout chosen for a JSON file.
    @NotNull ExportFormat format() {
        for (Map.Entry<ExportFormat, JBRadioButton> entry : layoutButtons.entrySet()) {
            if (entry.getValue().isSelected()) {
                return entry.getKey();
            }
        }
        return format;
    }

    /// What the user chose to write; the Summary, which has the hot spots, for a format of issues.
    @NotNull ExportContent content() {
        if (format().isIssues()) {
            return ExportContent.SUMMARY;
        }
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

    /// The button of a JSON layout; `null` when the file is not JSON.
    @TestOnly
    @Nullable JBRadioButton layoutButton(@NotNull ExportFormat layout) {
        return layoutButtons.get(layout);
    }

    @TestOnly
    JBLabel issuesNote() {
        return issuesNote;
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
