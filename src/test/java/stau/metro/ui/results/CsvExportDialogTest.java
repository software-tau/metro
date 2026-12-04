package stau.metro.ui.results;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.export.CsvOptions;
import stau.metro.export.CsvSeparator;
import stau.metro.i18n.StauLocale;

import javax.swing.*;
import java.util.Locale;

public class CsvExportDialogTest extends BasePlatformTestCase {

    private CsvExportDialog dialog;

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
        dialog = new CsvExportDialog(getProject(), new CsvOptions(CsvSeparator.SEMICOLON, true, false));

        assertEquals(CsvSeparator.SEMICOLON, dialog.separatorCombo().getItem());
        assertTrue(dialog.bomCheck().isSelected());
        assertFalse(dialog.idsCheck().isSelected());
        assertEquals(new CsvOptions(CsvSeparator.SEMICOLON, true, false), dialog.options());
    }

    public void testTheChoicesComeOutAsOptions() {
        dialog = new CsvExportDialog(getProject(), CsvOptions.DEFAULT);

        dialog.separatorCombo().setItem(CsvSeparator.TAB);
        dialog.bomCheck().setSelected(true);
        dialog.idsCheck().setSelected(false);

        assertEquals(new CsvOptions(CsvSeparator.TAB, true, false), dialog.options());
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
            final CsvExportDialog shown = new CsvExportDialog(getProject(), CsvOptions.DEFAULT);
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
