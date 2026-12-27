package stau.metro.ai;

import com.intellij.openapi.util.TextRange;
import junit.framework.TestCase;

/// The code of an element for a prompt: its lines, without its indentation nor the names of its authors, and cut when
/// it is too long.
public class ElementSourceTest extends TestCase {

    private static final String FILE = """
            package p;

            public class Shop {
                /**
                 * Sells.
                 *
                 * @author Somebody Else
                 * @return the price
                 */
                int sell() {

                    return 1;
                }
            }
            """;

    private static ElementSource of(String text, String from, String to) {
        final int start = text.indexOf(from);
        return ElementSource.of("p/Shop.java", "java", text,
                new TextRange(start, text.indexOf(to, start) + to.length()));
    }

    public void testTheLinesOfTheElementWithoutItsIndentationNorItsAuthor() {
        final ElementSource source = of(FILE, "/**", "return 1;\n    }");
        assertEquals("""
                /**
                 * Sells.
                 *
                 * @return the price
                 */
                int sell() {

                    return 1;
                }
                """, source.code());
        assertEquals(4, source.startLine());
        assertEquals(13, source.endLine());
        assertEquals(13, source.codeEnd());
        assertFalse(source.cut());
    }

    public void testTheAuthorGoesAndTheCommentStaysClosed() {
        assertEquals("/** Sells.\n * */\nint sell();\n",
                of("/** Sells.\n * @author Somebody */\nint sell();", "/**", "();").code());
        assertEquals("int sell();\n", of("/** @author Somebody */\nint sell();", "/**", "();").code());
        assertEquals("/// Sells.\nint sell();\n",
                of("/// Sells.\n/// @author Somebody\nint sell();", "///", "();").code());
        assertEquals("a line that only speaks of it", "// not an @author tag\nint a;\n",
                of("// not an @author tag\nint a;", "//", "a;").code());
    }

    public void testAnElementInTheMiddleOfALine() {
        final ElementSource source = of("class A { int b() { return 1; } int c() { return 2; } }", "int c", "2; }");
        assertEquals("int c() { return 2; }\n", source.code());
        assertEquals(1, source.startLine());
        assertEquals(1, source.endLine());
    }

    public void testALongElementIsCutAtTheEndOfALine() {
        final String line = "    int x = 1; // " + "x".repeat(80) + "\n";
        final ElementSource source = of("class Big {\n" + line.repeat(1000) + "}", "class", "}");
        assertTrue(source.cut());
        assertTrue(source.code().length() <= ElementSource.MAX_CODE);
        assertTrue("whole lines", source.code().endsWith(line));
        assertEquals(1002, source.endLine());
        assertEquals("the line of the file that the code ends at",
                source.code().lines().count(), source.codeEnd());
    }

    public void testALineLongerThanTheLimit() {
        final ElementSource source = of("class Big { /*" + "x".repeat(40_000) + "*/ }", "class", "*/ }");
        assertTrue(source.cut());
        assertEquals(ElementSource.MAX_CODE + 1, source.code().length());
        assertEquals(1, source.codeEnd());
    }
}
