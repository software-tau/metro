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

    public void testEveryFormatOffersEverythingTheRowsShownAndTheSummary() {
        for (ExportFormat format : ExportFormat.values()) {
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
