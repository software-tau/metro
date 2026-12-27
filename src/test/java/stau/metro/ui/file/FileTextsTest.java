package stau.metro.ui.file;

import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightVirtualFile;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.Languages;
import stau.metro.thresholds.Severity;

import java.util.List;
import java.util.Objects;

/// What is said of a file and of its elements.
public class FileTextsTest extends FileFixture {

    private FileMetrics metrics(String name, String text) {
        final PsiFile file = myFixture.configureByText(name, text);
        return Objects.requireNonNull(stateOf(file, false).metrics());
    }

    private static MeasuredElement element(FileMetrics metrics, String name) {
        return metrics.elements().stream().filter(each -> each.name().equals(name)).findFirst().orElseThrow();
    }

    public void testTheFirstLineSaysHowManyElementsAreBeyondAThreshold() {
        final var shop = metrics("Shop.java", SHOP);
        assertEquals(Severity.ERROR, FileTexts.severity(shop));
        Languages.english(() -> assertEquals("3 of 4 elements beyond a threshold", FileTexts.summary(shop)));
        Languages.spanish(() -> assertEquals("3 de 4 elementos fuera de umbral", FileTexts.summary(shop)));
    }

    public void testAFileWithinItsThresholds() {
        final var fine = metrics("Fine.java", "class Fine {\n" + branches("fine", 1) + "}\n");
        assertEquals(Severity.OK, FileTexts.severity(fine));
        Languages.english(() -> assertEquals("All 2 elements are within their thresholds", FileTexts.summary(fine)));
        Languages.spanish(() -> assertEquals("Los 2 elementos están dentro de sus umbrales", FileTexts.summary(fine)));
        final var one = metrics("One.java", "class One {}\n");
        Languages.english(() -> assertEquals("The only element is within its thresholds", FileTexts.summary(one)));
    }

    public void testTheAcceptedValuesAreCountedApart() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.branchy(int)", 12, "Generated"),
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.tangled(int)", 20, null)));
        final var shop = metrics("Shop.java", SHOP);
        Languages.english(() -> {
            assertEquals("2 of 4 elements beyond a threshold · 1 accepted value", FileTexts.summary(shop));
            assertEquals("1 accepted value", FileTexts.worst(element(shop, "branchy(int)")));
            final LiveValue generated = element(shop, "branchy(int)").accepted().getFirst();
            assertEquals("warning > 10 · accepted", FileTexts.limit(generated));
            assertEquals("Cyclomatic Complexity 12: beyond the warning threshold (> 10); accepted: Generated",
                    FileTexts.sentence(generated));
            final LiveValue worse = element(shop, "tangled(int)").beyond().stream()
                    .filter(each -> each.metric().equals(MethodMetrics.CYCLOMATIC_COMPLEXITY)).findFirst().orElseThrow();
            assertEquals("error > 20 · accepted at 20", FileTexts.limit(worse));
        });
    }

    public void testTheWorstValueInWords() {
        final var shop = metrics("Shop.java", SHOP);
        Languages.english(() -> {
            assertNull(FileTexts.worst(element(shop, "fine(int)")));
            assertEquals("Cyclomatic Complexity 12 > 10", FileTexts.worst(element(shop, "branchy(int)")));
            assertEquals("Cyclomatic Complexity 12 > 10", FileTexts.worstAndMore(element(shop, "branchy(int)")));
            assertEquals("Cyclomatic Complexity 22 > 20", FileTexts.worst(element(shop, "tangled(int)")));
            assertEquals("Cyclomatic Complexity 22 > 20, and 1 more",
                    FileTexts.worstAndMore(element(shop, "tangled(int)")));
        });
    }

    public void testTheNamesSayTheTypeUnlessItIsTheOnlyOne() {
        final var nested = metrics("Outer.java",
                "class Outer {\n    void run() {}\n    static class Inner {\n        void stop() {}\n    }\n}\n");
        final MeasuredElement outer = element(nested, "Outer");
        assertEquals("run()", FileTexts.nameInFile(element(nested, "run()"), outer));
        assertEquals("Outer.run()", FileTexts.nameInFile(element(nested, "run()"), null));
        assertEquals("Inner.stop()", FileTexts.nameInFile(element(nested, "stop()"), outer));
        assertEquals("Outer.Inner.stop()", FileTexts.nameInFile(element(nested, "stop()"), null));
    }

    // A file without values says why, in both languages, and only one with values says nothing
    public void testEveryKindOfFileWithoutValuesSaysWhy() {
        final LightVirtualFile file = new LightVirtualFile("Shop.kt", "");
        for (final FileState.Kind kind : FileState.Kind.values()) {
            if (kind == FileState.Kind.MEASURED) {
                continue;
            }
            final FileState state = kind == FileState.Kind.NO_EDITOR ? FileState.NO_EDITOR : FileState.of(kind, file);
            for (final String said : List.of(Languages.english(() -> FileTexts.message(state)),
                    Languages.spanish(() -> FileTexts.message(state)))) {
                assertNotNull(kind.toString(), said);
                assertEquals(said, kind != FileState.Kind.NO_EDITOR, said.contains("Shop.kt"));
            }
        }
        final PsiFile empty = myFixture.configureByText("Empty.java", "// nothing yet\n");
        Languages.english(() -> assertEquals("Empty.java has no class or method to measure.",
                FileTexts.message(stateOf(empty, false))));
        assertNull(FileTexts.message(stateOf(myFixture.configureByText("Shop.java", SHOP), false)));
    }
}
