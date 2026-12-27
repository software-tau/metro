package stau.metro.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.intellij.testFramework.DumbModeTestUtils;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.metrics.methods.MethodMetrics;

import java.util.List;
import java.util.stream.StreamSupport;

/// The tool that gives the metrics of a file as its code is now.
public class FileMetricsToolTest extends ToolsFixture {

    private JsonObject answer(String path) {
        return answer(() -> FileMetricsTool.answer(getProject(), path));
    }

    private String error(String path) {
        return error(() -> FileMetricsTool.answer(getProject(), path));
    }

    private static JsonObject element(JsonObject answer, String name) {
        return StreamSupport.stream(answer.getAsJsonArray("elements").spliterator(), false)
                .map(JsonElement::getAsJsonObject)
                .filter(element -> element.get("element").getAsString().equals(name)).findFirst().orElseThrow();
    }

    private static List<String> strings(JsonArray array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonElement::getAsString).toList();
    }

    public void testTheElementsWithTheirValuesTheWorstFirst() {
        myFixture.addFileToProject("p/Shop.java", SHOP);
        final JsonObject answer = answer("p/Shop.java");
        assertEquals("p/Shop.java", answer.get("file").getAsString());
        assertEquals("Quick health check", answer.get("profile").getAsString());
        assertEquals(4, answer.get("elementCount").getAsInt());
        assertEquals(3, answer.get("elementsBeyondThresholds").getAsInt());
        assertFalse(answer.has("elementsLeftOut"));

        final JsonObject first = answer.getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals("p.Shop.tangled(int)", first.get("element").getAsString());
        assertEquals("method", first.get("kind").getAsString());
        assertEquals("error", first.get("severity").getAsString());
        assertEquals(List.of("method.cc", "method.cognitive-complexity"),
                strings(first.getAsJsonArray("beyondThresholds")));
        assertEquals(22, first.getAsJsonObject("values").get("method.cc").getAsInt());
        assertTrue("at most four decimals", first.getAsJsonObject("values").get("method.mi").getAsString()
                .matches("\\d+\\.\\d{1,4}"));
        assertEquals("int tangled(int a) {",
                SHOP.lines().toList().get(first.get("startLine").getAsInt() - 1).strip());
        assertEquals("    }", SHOP.lines().toList().get(first.get("endLine").getAsInt() - 1));

        final JsonObject fine = element(answer, "p.Shop.fine(int)");
        assertFalse(fine.has("beyondThresholds"));
        assertFalse(fine.has("severity"));

        final JsonObject metric = StreamSupport.stream(answer.getAsJsonArray("metrics").spliterator(), false)
                .map(JsonElement::getAsJsonObject).filter(each -> each.get("id").getAsString().equals("method.cc"))
                .findFirst().orElseThrow();
        assertEquals("Cyclomatic Complexity", metric.get("name").getAsString());
        assertEquals(List.of("warning > 10", "error > 20"), strings(metric.getAsJsonArray("thresholds")));
    }

    public void testKotlinAndAnEditThatIsNotSaved() {
        myFixture.configureFromExistingVirtualFile(myFixture.addFileToProject("p/Shop.kt",
                "package p\n\nclass Shop {\n    fun run(a: Int): Int {\n        <caret>\n        return a\n    }\n}\n"
                        .replace("<caret>", "// here")).getVirtualFile());
        assertEquals(1, element(answer("p/Shop.kt"), "p.Shop.run(Int)").getAsJsonObject("values").get("method.cc")
                .getAsInt());
        myFixture.getEditor().getCaretModel().moveToOffset(getFile().getText().indexOf("// here"));
        myFixture.type("if (a > 1) println() ");
        assertEquals(2, element(answer("p/Shop.kt"), "p.Shop.run(Int)").getAsJsonObject("values").get("method.cc")
                .getAsInt());
    }

    public void testTheValuesThatTheProjectAccepts() {
        myFixture.addFileToProject("p/Shop.java", SHOP);
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                "p.Shop.tangled(int)", 22, "a parser")));
        final JsonObject tangled = element(answer("p/Shop.java"), "p.Shop.tangled(int)");
        assertEquals(List.of("method.cognitive-complexity"), strings(tangled.getAsJsonArray("beyondThresholds")));
        assertEquals(List.of("method.cc"), strings(tangled.getAsJsonArray("acceptedByTheProject")));
        assertEquals("warning", tangled.get("severity").getAsString());
    }

    public void testAFileWithManyElementsIsCutToTheWorst() {
        final StringBuilder text = new StringBuilder("package p;\n\nclass Big {\n");
        for (int i = 0; i < 100; i++) {
            text.append(branches("m" + i, 1));
        }
        myFixture.addFileToProject("p/Big.java", text.append(branches("tangled", 21)).append("}\n").toString());
        final JsonObject answer = answer("p/Big.java");
        assertEquals(102, answer.get("elementCount").getAsInt());
        assertEquals(FileMetricsTool.MAX_ELEMENTS, answer.getAsJsonArray("elements").size());
        assertEquals(102 - FileMetricsTool.MAX_ELEMENTS, answer.get("elementsLeftOut").getAsInt());
        element(answer, "p.Big.tangled(int)");
    }

    public void testWhatIsNotAFileWithMetrics() {
        myFixture.addFileToProject("p/Shop.java", SHOP);
        myFixture.addFileToProject("p/notes.txt", "text");
        assertTrue(error("p/Gone.java").startsWith("There is no 'p/Gone.java' in the project."));
        assertTrue(error("p").startsWith("'p' is a directory."));
        assertTrue(error("p/notes.txt").startsWith("Stau Metro does not measure 'p/notes.txt'."));
        for (final String outside : List.of("../other/Shop.java", "p/../../other/Shop.java", "/etc/hosts")) {
            assertTrue(outside, error(outside).startsWith("'" + outside + "' is outside the project."));
        }
        assertEquals("p/Shop.java", answer("p/../p/Shop.java").get("file").getAsString());
        assertEquals("p/Shop.java", answer("p\\Shop.java").get("file").getAsString());
    }

    public void testWhileTheIdeIsIndexing() {
        myFixture.addFileToProject("p/Shop.java", SHOP);
        DumbModeTestUtils.runInDumbModeSynchronously(getProject(),
                () -> assertTrue(error("p/Shop.java").startsWith("The IDE is indexing the project")));
    }
}
