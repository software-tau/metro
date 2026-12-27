package stau.metro.ui.results;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import stau.metro.export.CsvOptions;
import stau.metro.export.CsvSeparator;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.ui.UserHelp;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ExportDialogTest extends BasePlatformTestCase {

    private ExportDialog dialog;

    @Override
    protected void tearDown() throws Exception {
        try {
            if (dialog != null) {
                Disposer.dispose(dialog.getDisposable());
            }
        } finally {
            super.tearDown();
        }
    }

    public void testItStartsFromTheOptionsGiven() {
        dialog = new ExportDialog(getProject(), ExportFormat.CSV,
                new CsvOptions(CsvSeparator.SEMICOLON, true, false), false);

        assertEquals(CsvSeparator.SEMICOLON, dialog.separatorCombo().getItem());
        assertTrue(dialog.bomCheck().isSelected());
        assertFalse(dialog.idsCheck().isSelected());
        assertEquals(new CsvOptions(CsvSeparator.SEMICOLON, true, false), dialog.options());
    }

    public void testTheHelpOfTheDialogIsThatOfThePlugin() {
        dialog = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT, false);

        assertEquals(UserHelp.EXPORT, dialog.getHelpId());
    }

    public void testTheChoicesComeOutAsOptions() {
        dialog = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT, false);

        dialog.separatorCombo().setItem(CsvSeparator.TAB);
        dialog.bomCheck().setSelected(true);
        dialog.idsCheck().setSelected(false);

        assertEquals(new CsvOptions(CsvSeparator.TAB, true, false), dialog.options());
    }

    public void testEveryFormatOfTheResultsOffersEverythingTheRowsShownAndTheSummary() {
        for (ExportFormat format : ExportFormat.values()) {
            if (format.isIssues()) {
                continue;
            }
            final ExportDialog shown = new ExportDialog(getProject(), format, CsvOptions.DEFAULT, false);
            try {
                assertEquals(format.name(), ExportContent.ALL, shown.content(format));
                for (ExportContent content : ExportContent.offered()) {
                    assertNotNull(format + " " + content, shown.contentButton(content));
                }
                shown.contentButton(ExportContent.SHOWN_ROWS).doClick();
                assertEquals(format.name(), ExportContent.SHOWN_ROWS, shown.content(format));
                shown.contentButton(ExportContent.SUMMARY).doClick();
                assertEquals(format.name(), ExportContent.SUMMARY, shown.content(format));
                shown.contentButton(ExportContent.ALL).doClick();
                assertEquals(format.name(), ExportContent.ALL, shown.content(format));
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        }
    }

    // The formats of issues write the hot spots: there is no content to choose, and a note says what they have
    public void testTheFormatsOfIssuesAskForNoContent() {
        dialog = new ExportDialog(getProject(), ExportFormat.SARIF, CsvOptions.DEFAULT, false);

        for (ExportContent content : ExportContent.offered()) {
            assertFalse(content.name(), isShown(dialog, dialog.contentButton(content)));
        }
        assertEquals(ExportContent.SUMMARY, dialog.content(dialog.format()));
        assertEquals(ExportFormat.SARIF, dialog.format());
        assertTrue(isShown(dialog, dialog.issuesNote()));
        assertFalse(isShown(dialog, dialog.bomCheck()));
    }

    // CMP-04: the formats are in a list, and choosing one leaves in the dialog only what goes with it
    public void testChoosingAFormatChangesWhatTheDialogAsks() {
        dialog = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT, false);
        assertSame(dialog.formatCombo(), dialog.getPreferredFocusedComponent());
        assertTrue(isShown(dialog, dialog.contentButton(ExportContent.SHOWN_ROWS)));
        assertTrue(isShown(dialog, dialog.bomCheck()));
        assertFalse(isShown(dialog, dialog.issuesNote()));

        dialog.contentButton(ExportContent.SHOWN_ROWS).doClick();
        dialog.formatCombo().setItem(ExportFormat.SONAR);

        assertEquals(ExportFormat.SONAR, dialog.format());
        assertEquals(ExportContent.SUMMARY, dialog.content(ExportFormat.SONAR));
        assertFalse(isShown(dialog, dialog.contentButton(ExportContent.SHOWN_ROWS)));
        assertFalse(isShown(dialog, dialog.bomCheck()));
        assertTrue(isShown(dialog, dialog.issuesNote()));

        dialog.formatCombo().setItem(ExportFormat.JSON);

        assertEquals(ExportFormat.JSON, dialog.format());
        assertEquals(ExportContent.SHOWN_ROWS, dialog.content(ExportFormat.JSON));
        assertTrue(isShown(dialog, dialog.contentButton(ExportContent.SHOWN_ROWS)));
        assertFalse(isShown(dialog, dialog.bomCheck()));
        assertFalse(isShown(dialog, dialog.issuesNote()));
    }

    public void testTheListHasEveryFormatWithWhatItIsForInBothLanguages() {
        assertEquals(List.of("HTML report  To read or share", "CSV  For a spreadsheet", "JSON  For scripts",
                        "XML  For other tools", "SARIF  Hot spots, for GitHub code scanning",
                        "SonarQube external issues  Hot spots, for a SonarQube analysis",
                        "GitLab Code Quality report  Hot spots, for GitLab merge requests"),
                formatLabels(Locale.ENGLISH));
        assertEquals(List.of("Informe HTML  Para leer o compartir", "CSV  Para una hoja de cálculo",
                        "JSON  Para scripts", "XML  Para otras herramientas",
                        "SARIF  Puntos calientes, para GitHub code scanning",
                        "Incidencias externas de SonarQube  Puntos calientes, para un análisis de SonarQube",
                        "Informe de GitLab Code Quality  Puntos calientes, para las merge requests de GitLab"),
                formatLabels(StauLocale.SPANISH));
        assertEquals(ExportFormat.values().length, formatLabels(Locale.ENGLISH).size());
    }

    private List<String> formatLabels(Locale locale) {
        return StauLocale.withOverride(locale, () -> {
            final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT, false);
            try {
                final JList<ExportFormat> list = new JList<>();
                final List<String> labels = new ArrayList<>();
                for (int i = 0; i < shown.formatCombo().getItemCount(); i++) {
                    labels.add(((SimpleColoredComponent) shown.formatCombo().getRenderer()
                            .getListCellRendererComponent(list, shown.formatCombo().getItemAt(i), i, false, false))
                            .getCharSequence(false).toString());
                }
                return labels;
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        });
    }

    // CMP-10: no format writes the comparison, which is said only while there is one
    public void testAComparisonIsSaidNotToBeExported() {
        for (boolean comparing : new boolean[]{true, false}) {
            final ExportDialog shown =
                    new ExportDialog(getProject(), ExportFormat.HTML, CsvOptions.DEFAULT, comparing);
            try {
                assertEquals(comparing, isShown(shown, shown.comparisonNote()));
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        }
    }

    // The rows shown are those of the Summary while its filters hide some, and the note says which ones they are
    public void testTheNoteOfTheRowsShownSaysWhoseTheyAre() {
        dialog = new ExportDialog(getProject(), ExportFormat.HTML, CsvOptions.DEFAULT, false);
        assertTrue(isShown(dialog, dialog.shownRowsNote()));
        assertFalse(isShown(dialog, dialog.summaryRowsNote()));

        dialog.setRowsOfSummary();
        assertFalse(isShown(dialog, dialog.shownRowsNote()));
        assertTrue(isShown(dialog, dialog.summaryRowsNote()));
    }

    // The notes of about 200 characters were labels of one line and made the dialog as wide as the longest one
    public void testNoNoteMakesTheDialogWide() {
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                for (ExportFormat format : ExportFormat.values()) {
                    final ExportDialog shown =
                            new ExportDialog(getProject(), format, CsvOptions.DEFAULT, true);
                    try {
                        final int width = shown.panel().getPreferredSize().width;
                        assertTrue(locale + " " + format + ": " + width, width < JBUI.scale(800));
                    } finally {
                        Disposer.dispose(shown.getDisposable());
                    }
                }
                return null;
            });
        }
    }

    // "Everything" did not say of what, and each list started where its own label ended
    public void testTheContentHasItsLabelAndTheListsStartAtOnePlace() {
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT, false);
                try {
                    final List<JLabel> labels = UIUtil.findComponentsOfType(shown.panel(), JLabel.class);
                    assertTrue(labels.stream().anyMatch(
                            label -> MetroBundle.message("export.content").equals(label.getText())));
                    final List<Integer> widths = labels.stream()
                            .filter(label -> List.of(MetroBundle.message("export.format"),
                                    MetroBundle.message("export.csv.separator")).contains(label.getText()))
                            .map(label -> label.getPreferredSize().width).toList();
                    assertEquals(2, widths.size());
                    assertEquals(widths.get(0), widths.get(1));
                } finally {
                    Disposer.dispose(shown.getDisposable());
                }
                return null;
            });
        }
    }

    public void testTheContentChoicesAreExclusive() {
        dialog = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT, false);

        dialog.contentButton(ExportContent.SUMMARY).doClick();

        assertTrue(dialog.contentButton(ExportContent.SUMMARY).isSelected());
        assertFalse(dialog.contentButton(ExportContent.ALL).isSelected());
        assertFalse(dialog.contentButton(ExportContent.SHOWN_ROWS).isSelected());
    }

    public void testOnlyACsvExportAsksForTheCsvOptions() {
        for (ExportFormat format : ExportFormat.values()) {
            final ExportDialog shown = new ExportDialog(getProject(), format, CsvOptions.DEFAULT, false);
            try {
                assertEquals(format.name(), format == ExportFormat.CSV, isShown(shown, shown.bomCheck()));
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        }
    }

    // Whether the component is in the dialog and neither it nor what holds it is hidden
    private static boolean isShown(ExportDialog dialog, Component component) {
        for (Component each = component; each != null; each = each.getParent()) {
            if (each == dialog.panel()) {
                return true;
            }
            if (!each.isVisible()) {
                return false;
            }
        }
        return false;
    }

    public void testTheLineOfIdentifiersIsNotOfferedForTheSummary() {
        dialog = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT, false);
        assertTrue(dialog.idsCheck().isEnabled());

        dialog.contentButton(ExportContent.SUMMARY).doClick();
        assertFalse(dialog.idsCheck().isEnabled());

        dialog.contentButton(ExportContent.SHOWN_ROWS).doClick();
        assertTrue(dialog.idsCheck().isEnabled());
    }

    public void testTheContentIsOfferedByNameInBothLanguages() {
        assertEquals(List.of("Everything", "Only the rows shown", "Only the Summary"), contentLabels(Locale.ENGLISH));
        assertEquals(List.of("Todo", "Solo las filas mostradas", "Solo el Resumen"), contentLabels(StauLocale.SPANISH));
    }

    public void testTheTitleIsTheNameOfTheActionInBothLanguages() {
        assertEquals("Export Results", title(Locale.ENGLISH));
        assertEquals("Exportar resultados", title(StauLocale.SPANISH));
    }

    private String title(Locale locale) {
        return StauLocale.withOverride(locale, () -> {
            final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT, false);
            try {
                return shown.getTitle();
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        });
    }

    private List<String> contentLabels(Locale locale) {
        return StauLocale.withOverride(locale, () -> {
            final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT, false);
            try {
                final List<String> labels = new ArrayList<>();
                for (ExportContent content : ExportContent.offered()) {
                    labels.add(shown.contentButton(content).getText());
                }
                return labels;
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        });
    }

    public void testTheSeparatorsAreShownByNameInBothLanguages() {
        final String[] english = labels(Locale.ENGLISH);
        final String[] spanish = labels(StauLocale.SPANISH);

        assertEquals("Comma (,)", english[0]);
        assertEquals("Semicolon (;)", english[1]);
        assertEquals("Tab", english[2]);
        assertEquals("Coma (,)", spanish[0]);
        assertEquals("Punto y coma (;)", spanish[1]);
        assertEquals("Tabulador", spanish[2]);
    }

    @SuppressWarnings("unchecked")
    private String[] labels(Locale locale) {
        return StauLocale.withOverride(locale, () -> {
            final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT, false);
            try {
                shown.getContentPane();
                final JList<CsvSeparator> list = new JList<>(CsvSeparator.values());
                final String[] result = new String[CsvSeparator.values().length];
                for (CsvSeparator separator : CsvSeparator.values()) {
                    result[separator.ordinal()] = ((JLabel) shown.separatorCombo().getRenderer()
                            .getListCellRendererComponent(list, separator, separator.ordinal(), false, false))
                            .getText();
                }
                return result;
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        });
    }
}
