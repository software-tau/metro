package stau.metro.export;

import junit.framework.TestCase;
import stau.metro.thresholds.Severity;

import java.util.List;

public class MarkdownTableTest extends TestCase {

    public void testATableHasTheHeaderTheAlignmentsAndOneLinePerRow() {
        final String table = MarkdownTable.of(new String[]{"Method", "v(G)", "LOC"}, new boolean[]{false, true, true},
                List.of(new String[]{"A.m()", "3", "12"}, new String[]{"A.n()", "", "1,234"}));

        assertEquals("""
                | Method | v(G) | LOC |
                | --- | ---: | ---: |
                | A.m() | 3 | 12 |
                | A.n() |  | 1,234 |
                """, table);
    }

    public void testWithoutRowsTheTableIsTheHeaderAlone() {
        assertEquals("| a |\n| --- |\n", MarkdownTable.of(new String[]{"a"}, new boolean[]{false}, List.of()));
    }

    public void testWithoutColumnsThereIsNoTable() {
        assertEquals("", MarkdownTable.of(new String[0], new boolean[0], List.of()));
    }

    public void testAnEmptyHeaderCellKeepsItsColumn() {
        assertEquals("|  | Element |\n| --- | --- |\n| Error | A |\n",
                MarkdownTable.of(new String[]{"", "Element"}, new boolean[]{false, false},
                        List.<String[]>of(new String[]{"Error", "A"})));
    }

    public void testEveryRowNeedsACellPerColumnAndEveryColumnAnAlignment() {
        assertThrows(IllegalArgumentException.class, () -> MarkdownTable.of(new String[]{"a", "b"},
                new boolean[]{false}, List.of()));
        assertThrows(IllegalArgumentException.class, () -> MarkdownTable.of(new String[]{"a", "b"},
                new boolean[]{false, false}, List.<String[]>of(new String[]{"x"})));
    }

    public void testThePipeAndTheLineBreaksOfACellDoNotBreakTheTable() {
        final String table = MarkdownTable.of(new String[]{"a|b"}, new boolean[]{false},
                List.<String[]>of(new String[]{"x\ny\r\nz\tw"}));

        assertEquals("| a\\|b |\n| --- |\n| x y z w |\n", table);
    }

    public void testTheMarkdownOfANameIsEscaped() {
        assertEquals("p.Box\\<T\\>.get(Map\\<K, V\\>)", MarkdownTable.escape("p.Box<T>.get(Map<K, V>)"));
        assertEquals("\\`code\\`", MarkdownTable.escape("`code`"));
        assertEquals("Outer\\$Inner\\$1", MarkdownTable.escape("Outer$Inner$1"));
        assertEquals("\\_init\\_ \\*x\\* \\~\\~y\\~\\~", MarkdownTable.escape("_init_ *x* ~~y~~"));
        assertEquals("int\\[\\] \\&amp; a\\\\b", MarkdownTable.escape("int[] &amp; a\\b"));
    }

    public void testPlainTextIsLeftAsItIs() {
        for (String text : List.of("com.acme.Util.parse(String, int)", "25.00%", "1.234,5", "+4", "−30", "23/5",
                "Elements with problems: 2 of 850 · in error: 1")) {
            assertEquals(text, MarkdownTable.escape(text));
        }
    }

    public void testOneLineTurnsTabsAndLineBreaksIntoASpace() {
        assertEquals("a b c d", MarkdownTable.oneLine("a\tb\r\n\nc\nd"));
        assertEquals("a|b", MarkdownTable.oneLine("a|b"));
    }

    // At the start of a paragraph these would open a heading, a list item, a code block, a thematic break or a setext
    // underline, which a cell of a table never does
    public void testAParagraphDoesNotOpenABlock() {
        assertEquals("\\# 3 hot spots", MarkdownTable.paragraph("# 3 hot spots"));
        assertEquals("\\- a", MarkdownTable.paragraph("- a"));
        assertEquals("\\+ a", MarkdownTable.paragraph("+ a"));
        assertEquals("\\---", MarkdownTable.paragraph("---"));
        assertEquals("\\===", MarkdownTable.paragraph("==="));
        assertEquals("\\* a", MarkdownTable.paragraph("* a"));
        assertEquals("\\> a", MarkdownTable.paragraph("> a"));
        assertEquals("1\\. a", MarkdownTable.paragraph("1. a"));
        assertEquals("12\\) a", MarkdownTable.paragraph("12) a"));
        assertEquals("3\\.", MarkdownTable.paragraph("3."));
        assertEquals("code", MarkdownTable.paragraph("    code"));
        assertEquals("\\# a", MarkdownTable.paragraph("  # a"));
    }

    public void testAParagraphOtherwiseIsTheEscapedText() {
        assertEquals("Elements with problems: 2 of 850 · in error: 1",
                MarkdownTable.paragraph("Elements with problems: 2 of 850 · in error: 1"));
        assertEquals("12 of 30, a\\|b # c", MarkdownTable.paragraph("12 of 30,\na|b # c"));
        assertEquals("1.5 times", MarkdownTable.paragraph("1.5 times"));
    }

    public void testADocumentPutsTheHeadingAboveTheTable() {
        final String[] header = {"a"};
        final boolean[] right = {true};
        final List<String[]> rows = List.<String[]>of(new String[]{"1"});
        final String table = MarkdownTable.of(header, right, rows);

        assertEquals("\\# 2 of 3\n\n" + table, MarkdownTable.document("# 2 of 3", header, right, rows));
        assertEquals(table, MarkdownTable.document(null, header, right, rows));
        assertEquals(table, MarkdownTable.document(" ", header, right, rows));
    }

    public void testAValueBeyondAThresholdIsMarkedWithText() {
        assertEquals("23 " + MarkdownTable.ERROR_MARK, MarkdownTable.marked("23", Severity.ERROR));
        assertEquals("12 " + MarkdownTable.WARNING_MARK, MarkdownTable.marked("12", Severity.WARNING));
        assertEquals("4", MarkdownTable.marked("4", Severity.OK));
        assertEquals("4", MarkdownTable.marked("4", Severity.NONE));
        assertEquals("", MarkdownTable.mark(Severity.OK));
        assertFalse(MarkdownTable.WARNING_MARK.equals(MarkdownTable.ERROR_MARK));
    }

    private static void assertThrows(Class<? extends Throwable> type, Runnable code) {
        try {
            code.run();
            fail("Expected " + type.getSimpleName());
        } catch (Throwable thrown) {
            assertTrue(thrown.toString(), type.isInstance(thrown));
        }
    }
}
