package stau.metro.export;

import junit.framework.TestCase;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.function.Consumer;

public class JsonWriterTest extends TestCase {

    private static String write(Consumer<JsonWriter> body) {
        final StringWriter out = new StringWriter();
        final PrintWriter writer = new PrintWriter(out);
        body.accept(new JsonWriter(writer));
        writer.flush();
        return out.toString();
    }

    public void testAnObjectHasOneMemberPerLine() {
        final String text = write(json -> json.beginObject()
                .name("a").value("x")
                .name("b").value(2)
                .name("c").value(true)
                .name("d").nullValue()
                .endObject());

        assertEquals("{\n  \"a\": \"x\",\n  \"b\": 2,\n  \"c\": true,\n  \"d\": null\n}\n", text);
    }

    public void testNestedObjectsAndArraysAreIndented() {
        final String text = write(json -> json.beginObject()
                .name("list").beginArray().value("a").value("b").endArray()
                .name("inner").beginObject().name("k").value("v").endObject()
                .endObject());

        assertEquals("{\n  \"list\": [\n    \"a\",\n    \"b\"\n  ],\n  \"inner\": {\n    \"k\": \"v\"\n  }\n}\n", text);
    }

    public void testAnEmptyObjectAndAnEmptyArrayAreEmpty() {
        final String text = write(json -> json.beginObject()
                .name("o").beginObject().endObject()
                .name("a").beginArray().endArray()
                .endObject());

        assertEquals("{\n  \"o\": {},\n  \"a\": []\n}\n", text);
    }

    public void testACompactObjectAndWhatItHoldsAreOnOneLine() {
        final String text = write(json -> json.beginObject()
                .name("o").beginObject(true).name("a").value(1).name("b").beginArray().value(2).value(3).endArray()
                .endObject()
                .name("next").value("x")
                .endObject());

        assertEquals("{\n  \"o\": {\"a\": 1, \"b\": [2, 3]},\n  \"next\": \"x\"\n}\n", text);
    }

    public void testNumbersAreWrittenAsGiven() {
        final String text = write(json -> json.beginArray(true).number("0.0005").number("-12").value(7L).endArray());

        assertEquals("[0.0005, -12, 7]\n", text);
    }

    public void testStringsEscapeTheQuoteTheBackslashAndTheControlCharacters() {
        final String text = write(json -> json.beginArray(true)
                .value("a\"b\\c\n\r\t\b\f\u0000\u001f\u007f")
                .endArray());

        assertEquals("[\"a\\\"b\\\\c\\n\\r\\t\\b\\f\\u0000\\u001f\\u007f\"]\n", text);
    }

    public void testTheLineSeparatorsOfJavaScriptAreEscaped() {
        final String text = write(json -> json.beginArray(true).value("a b c").endArray());

        assertEquals("[\"a\\u2028b\\u2029c\"]\n", text);
    }

    public void testNonAsciiTextAndPairsOfSurrogatesAreKept() {
        final String text = write(json -> json.beginArray(true).value("ñ€😀").endArray());

        assertEquals("[\"ñ€😀\"]\n", text);
    }

    public void testASurrogateWithoutItsPairBecomesTheReplacementCharacter() {
        final String text = write(json -> json.beginArray(true).value("a\uD83Db").value("c\uDE00").endArray());

        assertEquals("[\"a�b\", \"c�\"]\n", text);
    }

    public void testANullStringIsNull() {
        final String text = write(json -> json.beginArray(true).value((String) null).endArray());

        assertEquals("[null]\n", text);
    }

    public void testNamesAreEscapedToo() {
        final String text = write(json -> json.beginObject(true).name("a\"b").value(1).endObject());

        assertEquals("{\"a\\\"b\": 1}\n", text);
    }
}
