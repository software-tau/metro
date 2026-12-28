package stau.metro.mcp;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.WriteAction;
import com.intellij.psi.PsiFile;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.Profiles;

import java.util.List;
import java.util.stream.StreamSupport;

/// The tool that gives the hot spots of the last run.
public class HotSpotsToolTest extends ToolsFixture {

    private PsiFile shop;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        shop = myFixture.addFileToProject("p/Shop.java", SHOP);
        myFixture.addFileToProject("q/Other.java",
                "package q;\n\nclass Other {\n" + branches("branchy", 11) + "}\n");
    }

    // A run of the whole project that has just finished, as the listeners of the project are told
    private void measure() {
        final MetricsProfile profile = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsRun run = BackgroundRun.calculate(getProject(), scope, profile, 60_000);
        run.setOrigin(profile, scope);
        MetricsRunListener.publish(getProject(), run, profile);
    }

    private JsonObject answer(String path, String severity, int limit) {
        return answer(() -> HotSpotsTool.answer(getProject(), path, severity, limit));
    }

    private String error(String path, String severity) {
        return error(() -> HotSpotsTool.answer(getProject(), path, severity, 10));
    }

    private static List<JsonObject> hotSpots(JsonObject answer) {
        return StreamSupport.stream(answer.getAsJsonArray("hotSpots").spliterator(), false)
                .map(JsonElement::getAsJsonObject).toList();
    }

    private static List<String> elements(JsonObject answer) {
        return hotSpots(answer).stream().map(hotSpot -> hotSpot.get("element").getAsString()).toList();
    }

    public void testTheHotSpotsOfTheRunTheWorstFirst() {
        measure();
        final JsonObject answer = answer(".", "all", 20);
        assertEquals("Quick health check", answer.get("profile").getAsString());
        assertTrue(answer.toString(), answer.get("measuredAt").getAsString().matches("\\d{4}-\\d\\d-\\d\\dT.*"));
        assertEquals(hotSpots(answer).size(), answer.get("hotSpotCount").getAsInt());
        assertFalse(answer.has("hotSpotsLeftOut"));
        assertFalse(answer.has("note"));
        assertContainsElements(elements(answer),
                "p.Shop.tangled(int)", "p.Shop.branchy(int)", "p.Shop", "q.Other.branchy(int)");

        final JsonObject worst = hotSpots(answer).getFirst();
        assertEquals("p.Shop.tangled(int)", worst.get("element").getAsString());
        assertEquals("method", worst.get("kind").getAsString());
        assertEquals("error", worst.get("severity").getAsString());
        assertEquals("p/Shop.java", worst.get("file").getAsString());
        assertEquals("int tangled(int a) {",
                SHOP.lines().toList().get(worst.get("startLine").getAsInt() - 1).strip());
        assertFalse(worst.has("changedSinceRun"));
        final JsonObject beyond = worst.getAsJsonArray("beyondThresholds").get(0).getAsJsonObject();
        assertEquals("method.cc", beyond.get("metric").getAsString());
        assertEquals(22, beyond.get("value").getAsInt());
        assertEquals("error", beyond.get("severity").getAsString());
        assertTrue(answer.toString(), answer.getAsJsonArray("metrics").toString().contains(
                "\"id\":\"method.cc\",\"name\":\"Cyclomatic Complexity\","
                        + "\"thresholds\":[\"warning > 10\",\"error > 20\"]"));
    }

    // The assistant goes from one tool to the other
    public void testTheLinesAreThoseOfTheToolOfTheFile() {
        myFixture.addFileToProject("p/Documented.java", """
                package p;

                class Documented {

                    /** What it does. */
                    @Deprecated
                """ + branches("tangled", 21) + "}\n");
        measure();
        final JsonObject hotSpot = hotSpots(answer("p/Documented.java", "error", 1)).getFirst();
        final JsonObject element = answer(() -> FileMetricsTool.answer(getProject(), "p/Documented.java"))
                .getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(5, hotSpot.get("startLine").getAsInt());
        for (final String member : List.of("element", "kind", "severity", "startLine", "endLine")) {
            assertEquals(member, element.get(member), hotSpot.get(member));
        }
    }

    public void testTheFilters() {
        measure();
        assertEquals(List.of("p.Shop.tangled(int)"), elements(answer("p", "error", 20)));
        assertDoesntContain(elements(answer("p/Shop.java", "warning", 20)),
                "p.Shop.tangled(int)", "q.Other.branchy(int)");
        assertEquals(List.of("q.Other.branchy(int)"), elements(answer("q", "ALL", 20)));
        final JsonObject one = answer("", "", 1);
        assertEquals(List.of("p.Shop.tangled(int)"), elements(one));
        assertEquals(one.get("hotSpotCount").getAsInt() - 1, one.get("hotSpotsLeftOut").getAsInt());
        assertTrue("no limit is the default one", elements(answer(".", "all", 0)).size() > 1);
    }

    public void testWhatTheProjectAcceptsAfterTheRunIsLeftOut() {
        measure();
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.tangled(int)", 22, null),
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "q.Other.branchy(int)", 12, null)));
        assertEmpty(elements(answer("q", "all", 20)));
        final JsonObject tangled = hotSpots(answer("p", "all", 20)).stream()
                .filter(each -> each.get("element").getAsString().equals("p.Shop.tangled(int)")).findFirst()
                .orElseThrow();
        assertEquals("its other value", "warning", tangled.get("severity").getAsString());
        assertEquals(1, tangled.getAsJsonArray("beyondThresholds").size());
    }

    public void testTheCodeThatHasChangedAfterTheRunIsMarked() throws Exception {
        measure();
        WriteAction.runAndWait(() -> shop.getVirtualFile().setBinaryContent(
                ("// new\n" + SHOP).getBytes(shop.getVirtualFile().getCharset()), -1,
                System.currentTimeMillis() + 60_000));
        final JsonObject answer = answer(".", "all", 20);
        assertTrue(answer.toString(), answer.get("note").getAsString().contains("get_file_code_metrics"));
        for (final JsonObject hotSpot : hotSpots(answer)) {
            assertEquals(hotSpot.toString(), hotSpot.get("element").getAsString().startsWith("p.Shop"),
                    hotSpot.has("changedSinceRun"));
        }
    }

    // Without them, an answer without hot spots would say that the project has none
    public void testTheMetricsThatFailedOrArePartial() {
        measure();
        assertFalse(answer(".", "all", 20).has("failedMetrics"));
        assertFalse(answer(".", "all", 20).has("partialMetrics"));

        final MetricsProfile profile = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final MetricsRun run = new MetricsRun();
        run.setOrigin(profile, new AnalysisScope(getProject()));
        run.setFailedMetrics(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY));
        run.setPartialMetrics(List.of(ClassMetrics.LINES_OF_CODE));
        MetricsRunListener.publish(getProject(), run, profile);

        final JsonObject answer = answer(".", "all", 20);
        assertEquals(0, answer.get("hotSpotCount").getAsInt());
        assertEquals("[\"" + ClassMetrics.WEIGHTED_METHOD_COMPLEXITY.getId() + "\",\"method.cc\"]",
                answer.get("failedMetrics").toString());
        assertEquals("[\"" + ClassMetrics.LINES_OF_CODE.getId() + "\"]", answer.get("partialMetrics").toString());
    }

    public void testWhatIsAskedForWrong() {
        measure();
        assertTrue(error("nowhere", "all").startsWith("There is no 'nowhere' in the project."));
        assertTrue(error("../elsewhere", "all").startsWith("'../elsewhere' is outside the project."));
        assertEquals("The severity 'fatal' does not exist. Use 'error', 'warning' or 'all'.", error(".", "fatal"));
    }

    // The class that Java sees in a Kotlin file counts the same in both answers
    public void testTheTopLevelFunctionsOfAKotlinFileInARunAndInTheFile() {
        final StringBuilder code = new StringBuilder("package k\n\n");
        for (int f = 0; f < 6; f++) {
            code.append("fun f").append(f).append("(a: Int): Int {\n    var b = a\n")
                    .append("    if (b == 1) b++\n".repeat(8)).append("    return b\n}\n\n");
        }
        myFixture.addFileToProject("k/Util.kt", code.toString());
        measure();
        final JsonObject ofRun = answer("k", "all", 20);
        final JsonObject ofFile = answer(() -> FileMetricsTool.answer(getProject(), "k/Util.kt"));
        assertEquals(List.of("k.UtilKt"), elements(ofRun));
        assertEquals(1, ofFile.get("elementsBeyondThresholds").getAsInt());
        assertTrue(ofFile.toString(), ofFile.toString().contains("k.UtilKt"));

        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "k.UtilKt", 54, "Legacy")));
        assertEquals(0, answer("k", "all", 20).get("hotSpotCount").getAsInt());
        assertEquals(0, answer(() -> FileMetricsTool.answer(getProject(), "k/Util.kt"))
                .get("elementsBeyondThresholds").getAsInt());
    }
}
