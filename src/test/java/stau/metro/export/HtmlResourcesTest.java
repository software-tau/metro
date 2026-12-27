package stau.metro.export;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.io.IOException;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class HtmlResourcesTest extends BasePlatformTestCase {

    public void testTheScriptAndTheStyleCanBeWrittenInsideTheirElements() throws IOException {
        for (String text : new String[]{HtmlResources.script(), HtmlResources.style()}) {
            assertFalse(text.contains("</"));
            assertFalse(text.contains("<!--"));
            assertFalse(text.contains("\r"));
            assertTrue(text.endsWith("\n"));
        }
    }

    // A name of the code is never read as markup
    public void testTheScriptWritesOnlyText() throws IOException {
        for (String unsafe : new String[]{"innerHTML", "outerHTML", "insertAdjacentHTML", "document.write", "eval(",
                "new Function", "setAttribute('on", "fetch(", "XMLHttpRequest", "import("}) {
            assertFalse(unsafe, HtmlResources.script().contains(unsafe));
        }
    }

    public void testTheTextsAreJsonThatCannotEndTheScript() {
        assertEquals("{\"a\":\"\\u003c/script\\u003e \\u003c!-- \\u0026amp;\"}",
                HtmlResources.escapeInScript("{\"a\":\"</script> <!-- &amp;\"}"));
        assertEquals("</script> <!-- &amp;", JsonParser.parseString(
                HtmlResources.escapeInScript("{\"a\":\"</script> <!-- &amp;\"}")).getAsJsonObject().get("a").getAsString());
    }

    public void testTheTextsOfTheScriptAreInTheLanguageOfThePlugin() throws IOException {
        final JsonObject english = JsonParser.parseString(english(HtmlResources::texts)).getAsJsonObject();
        final JsonObject spanish = JsonParser.parseString(spanish(HtmlResources::texts)).getAsJsonObject();

        assertEquals("Rows: {0} of {1}", english.get("rows").getAsString());
        assertEquals("Filas: {0} de {1}", spanish.get("rows").getAsString());
        assertEquals(".", english.get("decimal").getAsString());
        assertEquals(",", english.get("group").getAsString());
        assertEquals(",", spanish.get("decimal").getAsString());
        assertEquals(".", spanish.get("group").getAsString());
        assertEquals(english.keySet(), spanish.keySet());
        // every text is one that the script uses
        final String script = HtmlResources.script();
        for (String key : english.keySet()) {
            assertTrue(key, script.contains("texts." + key) || script.contains("'" + key + "'"));
        }
    }
}
