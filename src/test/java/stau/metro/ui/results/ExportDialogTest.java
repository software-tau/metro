package stau.metro.ui.results;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.export.CsvOptions;
import stau.metro.export.CsvSeparator;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.i18n.StauLocale;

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
                new CsvOptions(CsvSeparator.SEMICOLON, true, false));

        assertEquals(CsvSeparator.SEMICOLON, dialog.separatorCombo().getItem());
        assertTrue(dialog.bomCheck().isSelected());
        assertFalse(dialog.idsCheck().isSelected());
        assertEquals(new CsvOptions(CsvSeparator.SEMICOLON, true, false), dialog.options());
    }

    public void testTheChoicesComeOutAsOptions() {
        dialog = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT);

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
            final ExportDialog shown = new ExportDialog(getProject(), format, CsvOptions.DEFAULT);
            try {
                assertEquals(format.name(), ExportContent.ALL, shown.content());
                for (ExportContent content : ExportContent.values()) {
                    assertNotNull(format + " " + content, shown.contentButton(content));
                }
                shown.contentButton(ExportContent.SHOWN_ROWS).doClick();
                assertEquals(format.name(), ExportContent.SHOWN_ROWS, shown.content());
                shown.contentButton(ExportContent.SUMMARY).doClick();
                assertEquals(format.name(), ExportContent.SUMMARY, shown.content());
                shown.contentButton(ExportContent.ALL).doClick();
                assertEquals(format.name(), ExportContent.ALL, shown.content());
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        }
    }

    // The formats of issues write the hot spots: there is no content to choose, and a note says what they have
    public void testTheFormatsOfIssuesAskForNoContent() {
        dialog = new ExportDialog(getProject(), ExportFormat.SARIF, CsvOptions.DEFAULT);

        for (ExportContent content : ExportContent.values()) {
            assertFalse(content.name(), dialog.contentButton(content).isEnabled());
        }
        assertEquals(ExportContent.SUMMARY, dialog.content());
        assertEquals(ExportFormat.SARIF, dialog.format());
        assertTrue(isShowing(dialog.panel(), dialog.issuesNote()));
        assertTrue(dialog.issuesNote().isVisible());
        assertNull(dialog.layoutButton(ExportFormat.SONAR));
        assertFalse(isShowing(dialog.panel(), dialog.bomCheck()));
    }

    // A JSON file can be the results or the SonarQube issues; the dialog asks which
    public void testAJsonFileOffersTheResultsOrTheSonarQubeIssues() {
        dialog = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT);
        assertEquals(ExportFormat.JSON, dialog.format());
        assertTrue(dialog.layoutButton(ExportFormat.JSON).isSelected());
        assertTrue(dialog.contentButton(ExportContent.SHOWN_ROWS).isEnabled());
        assertFalse(dialog.issuesNote().isVisible());

        dialog.contentButton(ExportContent.SHOWN_ROWS).doClick();
        dialog.layoutButton(ExportFormat.SONAR).doClick();

        assertEquals(ExportFormat.SONAR, dialog.format());
        assertEquals(ExportContent.SUMMARY, dialog.content());
        assertFalse(dialog.contentButton(ExportContent.SHOWN_ROWS).isEnabled());
        assertTrue(dialog.issuesNote().isVisible());

        dialog.layoutButton(ExportFormat.JSON).doClick();

        assertEquals(ExportFormat.JSON, dialog.format());
        assertEquals(ExportContent.SHOWN_ROWS, dialog.content());
        assertTrue(dialog.contentButton(ExportContent.SHOWN_ROWS).isEnabled());
    }

    public void testASonarJsonFileStartsAsTheSonarQubeIssues() {
        dialog = new ExportDialog(getProject(), ExportFormat.SONAR, CsvOptions.DEFAULT);

        assertEquals(ExportFormat.SONAR, dialog.format());
        assertTrue(dialog.layoutButton(ExportFormat.SONAR).isSelected());
        assertFalse(dialog.layoutButton(ExportFormat.JSON).isSelected());
        assertEquals(ExportContent.SUMMARY, dialog.content());
    }

    // MTR-197
    public void testAJsonFileCanBeTheGitLabReportToo() {
        dialog = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT);

        dialog.layoutButton(ExportFormat.CODE_QUALITY).doClick();

        assertEquals(ExportFormat.CODE_QUALITY, dialog.format());
        assertFalse(dialog.layoutButton(ExportFormat.JSON).isSelected());
        assertFalse(dialog.contentButton(ExportContent.ALL).isEnabled());
        assertTrue(dialog.issuesNote().isVisible());
    }

    public void testACodeQualityJsonFileStartsAsTheGitLabReport() {
        dialog = new ExportDialog(getProject(), ExportFormat.CODE_QUALITY, CsvOptions.DEFAULT);

        assertEquals(ExportFormat.CODE_QUALITY, dialog.format());
        assertTrue(dialog.layoutButton(ExportFormat.CODE_QUALITY).isSelected());
        assertEquals(ExportContent.SUMMARY, dialog.content());
        assertSame(dialog.layoutButton(ExportFormat.CODE_QUALITY), dialog.getPreferredFocusedComponent());
    }

    public void testOnlyAJsonFileOffersTheLayouts() {
        for (ExportFormat format : ExportFormat.values()) {
            final ExportDialog shown = new ExportDialog(getProject(), format, CsvOptions.DEFAULT);
            try {
                assertEquals(format.name(), format.isJson(), shown.layoutButton(ExportFormat.SONAR) != null);
                assertEquals(format.name(), format.isJson(), shown.layoutButton(ExportFormat.CODE_QUALITY) != null);
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        }
    }

    public void testTheJsonLayoutsAreOfferedByNameInBothLanguages() {
        assertEquals(List.of("Stau Metro JSON", "SonarQube external issues", "GitLab Code Quality report"),
                layoutLabels(Locale.ENGLISH));
        assertEquals(List.of("JSON de Stau Metro", "Incidencias externas de SonarQube",
                        "Informe de GitLab Code Quality"),
                layoutLabels(StauLocale.SPANISH));
    }

    private List<String> layoutLabels(Locale locale) {
        return StauLocale.withOverride(locale, () -> {
            final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT);
            try {
                return List.of(shown.layoutButton(ExportFormat.JSON).getText(),
                        shown.layoutButton(ExportFormat.SONAR).getText(),
                        shown.layoutButton(ExportFormat.CODE_QUALITY).getText());
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        });
    }

    public void testTheTitleOfAnIssuesExportNamesTheTypeOfFile() {
        assertEquals("Export to SARIF", titleOf(ExportFormat.SARIF));
        assertEquals("Export to JSON", titleOf(ExportFormat.SONAR));
        assertEquals("Export to JSON", titleOf(ExportFormat.CODE_QUALITY));
    }

    private String titleOf(ExportFormat format) {
        return StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ExportDialog shown = new ExportDialog(getProject(), format, CsvOptions.DEFAULT);
            try {
                return shown.getTitle();
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        });
    }

    public void testTheContentChoicesAreExclusive() {
        dialog = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT);

        dialog.contentButton(ExportContent.SUMMARY).doClick();

        assertTrue(dialog.contentButton(ExportContent.SUMMARY).isSelected());
        assertFalse(dialog.contentButton(ExportContent.ALL).isSelected());
        assertFalse(dialog.contentButton(ExportContent.SHOWN_ROWS).isSelected());
    }

    public void testOnlyACsvExportAsksForTheCsvOptions() {
        for (ExportFormat format : ExportFormat.values()) {
            final ExportDialog shown = new ExportDialog(getProject(), format, CsvOptions.DEFAULT);
            try {
                assertEquals(format.name(), format == ExportFormat.CSV, isShowing(shown.panel(),
                        shown.bomCheck()));
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        }
    }

    private static boolean isShowing(Container container, Component component) {
        for (Component child : container.getComponents()) {
            if (child == component || child instanceof Container inner && isShowing(inner, component)) {
                return true;
            }
        }
        return false;
    }

    public void testTheLineOfIdentifiersIsNotOfferedForTheSummary() {
        dialog = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT);
        assertTrue(dialog.idsCheck().isEnabled());

        dialog.contentButton(ExportContent.SUMMARY).doClick();
        assertFalse(dialog.idsCheck().isEnabled());

        dialog.contentButton(ExportContent.SHOWN_ROWS).doClick();
        assertTrue(dialog.idsCheck().isEnabled());
    }

    public void testTheContentIsOfferedByNameInBothLanguages() {
        assertEquals(List.of("Everything", "Only the rows shown", "Only the Summary"), contentLabels(Locale.ENGLISH));
        assertEquals(List.of("Todo", "Solo filas mostradas", "Solo Resumen"), contentLabels(StauLocale.SPANISH));
    }

    public void testTheTitleNamesTheFormatInBothLanguages() {
        assertEquals("Export to JSON", title(Locale.ENGLISH));
        assertEquals("Exportar a JSON", title(StauLocale.SPANISH));
    }

    private String title(Locale locale) {
        return StauLocale.withOverride(locale, () -> {
            final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT);
            try {
                return shown.getTitle();
            } finally {
                Disposer.dispose(shown.getDisposable());
            }
        });
    }

    private List<String> contentLabels(Locale locale) {
        return StauLocale.withOverride(locale, () -> {
            final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.JSON, CsvOptions.DEFAULT);
            try {
                final List<String> labels = new ArrayList<>();
                for (ExportContent content : ExportContent.values()) {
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
            final ExportDialog shown = new ExportDialog(getProject(), ExportFormat.CSV, CsvOptions.DEFAULT);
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
