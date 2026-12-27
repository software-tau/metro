package stau.metro.ui.results;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import org.jetbrains.annotations.TestOnly;
import stau.metro.export.CsvOptions;
import stau.metro.export.CsvSeparator;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.StauMetroConfigurable;
import stau.metro.ui.UserHelp;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.EnumMap;
import java.util.Map;

/// Asks for the choices of an export, before its file: the format, from a list that says what each one is for, and
/// what goes with it. A format of the results offers what to write (everything, only the rows the tables show, or only
/// the Summary) and CSV also the separator, the byte order mark for Excel and the line of metric identifiers. The
/// formats of issues (SARIF, SonarQube and GitLab) write the hot spots only, so the content is not asked for them, and
/// a note says what they have. The format and the CSV options start from the ones given, which are those of the last
/// export; the content always starts as everything.
final class ExportDialog extends DialogWrapper {

    // The formats in the order of the list: that to read, the other ones of the results, then those of issues
    private static final ExportFormat[] FORMATS = {ExportFormat.HTML, ExportFormat.CSV, ExportFormat.JSON,
            ExportFormat.XML, ExportFormat.SARIF, ExportFormat.SONAR, ExportFormat.CODE_QUALITY};

    private static final int NOTE_INDENT = 28;
    // Over the option after a note, so that each note goes with the option above it
    private static final int AFTER_NOTE = 8;

    private final ComboBox<ExportFormat> formatCombo = new ComboBox<>(FORMATS);
    private final Map<ExportContent, JBRadioButton> contentButtons = new EnumMap<>(ExportContent.class);
    // "Everything" is only the tables for the formats that have no place for the Summary next to them
    private final JComponent allTablesNote = noteOfButton("export.content.all.note.tables");
    private final JComponent allNote = noteOfButton("export.content.all.note.summary");
    // The rows shown are those of the tables or, while its filters hide some, those of the Summary
    private final JComponent shownRowsNote = noteOfButton("export.content.shown-rows.note");
    private final JComponent summaryRowsNote = noteOfButton("export.content.shown-rows.note.summary");
    private final JComponent issuesNote = StauMetroConfigurable.note("export.issues.note");
    private final JComponent sonarNote = StauMetroConfigurable.note("export.issues.sonar.note");
    private final JComponent codeQualityNote = StauMetroConfigurable.note("export.issues.codequality.note");
    private final JComponent comparisonNote = StauMetroConfigurable.note("export.comparison.note");
    private final ComboBox<CsvSeparator> separatorCombo = new ComboBox<>(CsvSeparator.values());
    private final JBCheckBox bomCheck = new JBCheckBox(MetroBundle.message("export.csv.bom"));
    private final JBCheckBox idsCheck = new JBCheckBox(MetroBundle.message("export.csv.ids"));
    private JComponent contentPanel;
    private JComponent csvPanel;
    private JComponent panel;

    /// @param format    the format to start from
    /// @param initial   the CSV options to start from; they are shown only for CSV
    /// @param comparing whether the view shows a comparison, which no format writes
    ExportDialog(@Nullable Project project, @NotNull ExportFormat format, @NotNull CsvOptions initial,
                 boolean comparing) {
        super(project, false);
        formatCombo.setItem(format);
        formatCombo.addActionListener(event -> formatChanged());
        comparisonNote.setVisible(comparing);
        summaryRowsNote.setVisible(false);
        final ButtonGroup group = new ButtonGroup();
        for (ExportContent content : ExportContent.offered()) {
            final JBRadioButton button = new JBRadioButton(label(content), content == ExportContent.ALL);
            button.addActionListener(event -> contentChanged());
            group.add(button);
            contentButtons.put(content, button);
        }
        separatorCombo.setItem(initial.separator());
        bomCheck.setSelected(initial.bom());
        idsCheck.setSelected(initial.metricIds());
        setTitle(MetroBundle.message("export.title"));
        // The file comes next
        setOKButtonText(MetroBundle.message("export.ok"));
        init();
        formatChanged();
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        formatCombo.setRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends ExportFormat> list, ExportFormat format,
                                                 int index, boolean selected, boolean hasFocus) {
                if (format != null) {
                    append(name(format));
                    append("  " + description(format), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
            }
        });
        separatorCombo.setRenderer(new SimpleListCellRenderer<>() {
            @Override
            public void customize(@NotNull JList<? extends CsvSeparator> list, CsvSeparator separator, int index,
                                  boolean selected, boolean hasFocus) {
                setText(separator == null ? "" : label(separator));
            }
        });
        // The two lists start at one place, although the one of CSV is in a panel of its own
        final JBLabel formatLabel = new JBLabel(MetroBundle.message("export.format"));
        final JBLabel separatorLabel = new JBLabel(MetroBundle.message("export.csv.separator"));
        final Dimension labelSize = new Dimension(
                Math.max(formatLabel.getPreferredSize().width, separatorLabel.getPreferredSize().width),
                formatLabel.getPreferredSize().height);
        formatLabel.setPreferredSize(labelSize);
        separatorLabel.setPreferredSize(labelSize);
        contentPanel = FormBuilder.createFormBuilder()
                .addComponent(new JBLabel(MetroBundle.message("export.content")))
                .addComponent(contentButtons.get(ExportContent.ALL))
                .addComponent(allTablesNote, 0)
                .addComponent(allNote, 0)
                .addComponent(contentButtons.get(ExportContent.SHOWN_ROWS), AFTER_NOTE)
                .addComponent(shownRowsNote, 0)
                .addComponent(summaryRowsNote, 0)
                .addComponent(contentButtons.get(ExportContent.SUMMARY), AFTER_NOTE)
                .addComponent(noteOfButton("export.content.summary.note"), 0)
                .getPanel();
        csvPanel = FormBuilder.createFormBuilder()
                .addVerticalGap(UIUtil.DEFAULT_VGAP)
                .addLabeledComponent(separatorLabel, separatorCombo)
                .addComponent(bomCheck)
                .addComponent(noteOfButton("export.csv.bom.note"), 0)
                .addComponent(idsCheck, AFTER_NOTE)
                .addComponent(noteOfButton("export.csv.ids.note"), 0)
                .getPanel();
        // As wide as the notes: a list by itself keeps the width of its texts
        final JPanel formats = new JPanel(new BorderLayout());
        formats.add(formatCombo, BorderLayout.CENTER);
        panel = FormBuilder.createFormBuilder()
                .addLabeledComponent(formatLabel, formats)
                .addVerticalGap(UIUtil.DEFAULT_VGAP)
                .addComponent(contentPanel)
                .addComponent(issuesNote)
                .addComponent(sonarNote)
                .addComponent(codeQualityNote)
                .addComponent(csvPanel)
                .addVerticalGap(UIUtil.DEFAULT_VGAP)
                .addComponent(comparisonNote)
                .getPanel();
        return panel;
    }

    // The Summary has no table, so there is no line of identifiers to add under a header
    private void contentChanged() {
        idsCheck.setEnabled(!contentButtons.get(ExportContent.SUMMARY).isSelected());
    }

    // The note of a radio button or a check box starts where its text does
    private static JComponent noteOfButton(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key) {
        final JComponent note = StauMetroConfigurable.note(key);
        note.setBorder(JBUI.Borders.emptyLeft(NOTE_INDENT));
        return note;
    }

    // Only what goes with the format is there. The issues have no content to choose: the hot spots, which the note
    // describes
    private void formatChanged() {
        final ExportFormat format = format();
        contentPanel.setVisible(!format.isIssues());
        final boolean onlyTables = format == ExportFormat.CSV || format == ExportFormat.XML;
        allTablesNote.setVisible(onlyTables);
        allNote.setVisible(!onlyTables);
        issuesNote.setVisible(format.isIssues());
        sonarNote.setVisible(format == ExportFormat.SONAR);
        codeQualityNote.setVisible(format == ExportFormat.CODE_QUALITY);
        csvPanel.setVisible(format == ExportFormat.CSV);
        if (isShowing()) {
            pack();
        }
    }

    static @Nls String name(@NotNull ExportFormat format) {
        return switch (format) {
            case CSV -> MetroBundle.message("export.format.csv");
            case HTML -> MetroBundle.message("export.format.html");
            case JSON -> MetroBundle.message("export.format.json");
            case XML -> MetroBundle.message("export.format.xml");
            case SARIF -> MetroBundle.message("export.format.sarif");
            case SONAR -> MetroBundle.message("export.format.sonar");
            case CODE_QUALITY -> MetroBundle.message("export.format.codequality");
        };
    }

    // What the format is for
    static @Nls String description(@NotNull ExportFormat format) {
        return switch (format) {
            case CSV -> MetroBundle.message("export.format.csv.description");
            case HTML -> MetroBundle.message("export.format.html.description");
            case JSON -> MetroBundle.message("export.format.json.description");
            case XML -> MetroBundle.message("export.format.xml.description");
            case SARIF -> MetroBundle.message("export.format.sarif.description");
            case SONAR -> MetroBundle.message("export.format.sonar.description");
            case CODE_QUALITY -> MetroBundle.message("export.format.codequality.description");
        };
    }

    private static @Nls String label(ExportContent content) {
        return switch (content) {
            case ALL -> MetroBundle.message("export.content.all");
            case SHOWN_ROWS, SHOWN_HOT_SPOTS -> MetroBundle.message("export.content.shown-rows");
            case SUMMARY -> MetroBundle.message("export.content.summary");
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
    protected @NonNls String getHelpId() {
        return UserHelp.EXPORT;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return formatCombo;
    }

    /// Says that the rows shown are those of the hot spots that the filters of the Summary leave, not those of the
    /// tables. Before the dialog is shown.
    void setRowsOfSummary() {
        shownRowsNote.setVisible(false);
        summaryRowsNote.setVisible(true);
    }

    /// The format chosen.
    @NotNull ExportFormat format() {
        return formatCombo.getItem();
    }

    /// What the user chose to write; the Summary, which has the hot spots, for a format of issues.
    ///
    /// @param format the format of the file, which may be another than the one chosen here if its name says so
    @NotNull ExportContent content(@NotNull ExportFormat format) {
        if (format.isIssues()) {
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

    @TestOnly
    ComboBox<ExportFormat> formatCombo() {
        return formatCombo;
    }

    @TestOnly
    JComponent shownRowsNote() {
        return shownRowsNote;
    }

    @TestOnly
    JComponent summaryRowsNote() {
        return summaryRowsNote;
    }

    @TestOnly
    JComponent issuesNote() {
        return issuesNote;
    }

    @TestOnly
    JComponent comparisonNote() {
        return comparisonNote;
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
