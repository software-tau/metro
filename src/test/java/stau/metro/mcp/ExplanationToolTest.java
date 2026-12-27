package stau.metro.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.stream.StreamSupport;

/// The tool that says what a metric measures.
public class ExplanationToolTest extends ToolsFixture {

    private JsonArray metrics(String name) {
        return answer(() -> ExplanationTool.answer(getProject(), name)).getAsJsonArray("metrics");
    }

    private String error(String name) {
        return error(() -> ExplanationTool.answer(getProject(), name));
    }

    private static List<String> ids(JsonArray metrics) {
        return StreamSupport.stream(metrics.spliterator(), false).map(JsonElement::getAsJsonObject)
                .map(metric -> metric.get("id").getAsString()).toList();
    }

    public void testAMetricByItsId() {
        final JsonArray metrics = metrics("method.cognitive-complexity");
        assertEquals(1, metrics.size());
        final JsonObject metric = metrics.get(0).getAsJsonObject();
        assertEquals("Cognitive Complexity", metric.get("name").getAsString());
        assertEquals("CogC", metric.get("abbreviation").getAsString());
        assertEquals("method", metric.get("measures").getAsString());
        assertTrue(metric.toString(), metric.get("summary").getAsString().startsWith("How hard the method is to read"));
        assertEquals("Reduce nesting or extract methods.", metric.get("whatToDo").getAsString());
        assertEquals("worse", metric.get("higherIs").getAsString());
        assertEquals("[\"warning > 15\",\"error > 25\"]", metric.getAsJsonArray("thresholds").toString());
        assertTrue(metric.get("calculatedByTheProfile").getAsBoolean());
        assertFalse("plain text", metric.toString().contains("<code>"));
    }

    public void testByItsNameOrItsAbbreviationInAnyCase() {
        assertContainsElements(ids(metrics("cognitive complexity")), "method.cognitive-complexity");
        assertContainsElements(ids(metrics("V(g)")), "method.cc");
        assertTrue("one of each level", metrics("LOC").size() > 1);
    }

    public void testAMetricThatDoesNotExist() {
        assertTrue(error("cognitive"), error("cognitive").startsWith(
                "There is no metric 'cognitive'. These are similar: "));
        assertTrue(error("cognitive"), error("cognitive").contains(
                "method.cognitive-complexity (Cognitive Complexity)"));
        assertTrue(error("beauty"), error("beauty").startsWith(
                "There is no metric 'beauty'. Use the id of a metric in the answers of the other tools"));
        assertTrue(error(" "), error(" ").startsWith("There is no metric ' '."));
    }
}
