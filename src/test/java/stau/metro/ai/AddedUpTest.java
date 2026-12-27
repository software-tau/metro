package stau.metro.ai;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiJavaFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.breakdown.BreakdownTestSupport;
import stau.metro.core.Metric;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.Languages;

import java.util.List;
import java.util.Objects;

/// What the prompt says of the parts of a value.
public class AddedUpTest extends BasePlatformTestCase {

    private static final String SHOP = """
            package p;
            class Shop {
                int sell(int a, int b) {
                    if (a > 0) {
                        if (b > 0) {
                            return b;
                        }
                    }
                    return a;
                }
            }
            """;

    private List<String> linesOf(String code, String metricId, double value) {
        final PsiClass owner = ((PsiJavaFile) myFixture.configureByText("Shop.java", code)).getClasses()[0];
        final Metric metric = Objects.requireNonNull(MetricsProfileRepository.getInstance().getMetric(metricId));
        final PromptValue asked = new PromptValue(metric, value, List.of(), true, List.of());
        return Languages.english(() -> BreakdownTestSupport.inBackground(
                () -> AddedUp.linesOf(owner.getMethods()[0], asked)));
    }

    public void testEachPartWithItsLineItsCodeAndItsReason() {
        assertEquals(List.of("+1, line 4: `if (a > 0)` (if)", "+2, line 5: `if (b > 0)` (if, 1 for nesting)"),
                linesOf(SHOP, "method.cognitive-complexity", 3));
    }

    public void testNothingWhenTheCodeAddsUpToAnotherValue() {
        assertEquals(List.of(), linesOf(SHOP, "method.cognitive-complexity", 7));
    }

    public void testNothingForAMetricThatIsNotToldInParts() {
        assertEquals(List.of(), linesOf(SHOP, "method.ncloc", 8));
    }

    public void testTheOnesThatAddTheMostAndTheRestInOneLine() {
        final List<String> lines = linesOf(methodWithIfs(AddedUp.MAX_PARTS + 4), "method.cognitive-complexity",
                AddedUp.MAX_PARTS + 4 + 1);
        assertEquals(AddedUp.MAX_PARTS + 1, lines.size());
        assertEquals("the nested one is among them", 1, lines.stream().filter(line -> line.startsWith("+2")).count());
        assertEquals("4 more parts that add 4", lines.getLast());
    }

    // As many ifs as asked for, the last one nested in a loop
    private static @NotNull String methodWithIfs(int count) {
        final StringBuilder code = new StringBuilder("package p;\nclass Shop {\n    void sell(int a) {\n");
        for (int i = 0; i < count - 2; i++) {
            code.append("        if (a == ").append(i).append(") { a++; }\n");
        }
        return code.append("        while (a > 0) { if (a == 9) { a--; } }\n    }\n}\n").toString();
    }
}
