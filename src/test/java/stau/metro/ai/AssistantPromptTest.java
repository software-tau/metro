package stau.metro.ai;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.Languages;
import stau.metro.thresholds.ThresholdResolver;

import java.util.List;
import java.util.Objects;

/// The text that asks an assistant to improve an element.
public class AssistantPromptTest extends BasePlatformTestCase {

    private static final String CODE = "int sell(int a) {\n    return a;\n}\n";
    private static final ElementSource SOURCE =
            new ElementSource("src/p/Shop.java", 1210, 1212, "java", CODE, 1212, false);

    private static PromptValue value(String metricId, double value, boolean ofFile, String... addedUp) {
        final Metric metric = Objects.requireNonNull(MetricsProfileRepository.getInstance().getMetric(metricId));
        return new PromptValue(metric, value, ThresholdResolver.effectiveLimits(new MetricInstance(metric)), ofFile,
                List.of(addedUp));
    }

    private static PromptSubject method(ElementSource source, boolean outdated, PromptValue... values) {
        return new PromptSubject(MetricLevel.METHOD, "p.Shop.sell(int)", source, List.of(values), outdated);
    }

    public void testAMethodInEnglish() {
        assertEquals("""
                Refactor the method `p.Shop.sell(int)` to bring the values below within their thresholds, without \
                changing what it does.

                It is in `src/p/Shop.java`, lines 1210 to 1212.

                Its values beyond a threshold:
                - Cyclomatic Complexity: 22 (warning > 10, error > 20). Number of independent paths through the method.
                - Cognitive Complexity: 21 (warning > 15, error > 25). How hard the method is to read, as a score \
                that adds up the breaks in its linear flow and penalizes nesting.

                ```java
                int sell(int a) {
                    return a;
                }
                ```

                Conditions:
                - Keep the behavior, including the exceptions and the side effects, and the public API.
                - Prefer to extract methods with names that say what they do. The new ones must be within the same \
                thresholds.
                - If this code has no tests, propose first the ones that check what it does now.

                To check the result, get the new values of Cyclomatic Complexity, Cognitive Complexity with the tool \
                `get_file_code_metrics`, if you have it. If not, ask me for them: Stau Metro calculates them.
                """, Languages.english(() -> AssistantPrompt.of(method(SOURCE, false, value("method.cc", 22, true),
                value("method.cognitive-complexity", 21, true)), true)));
    }

    public void testAClassInSpanishWithoutTools() {
        assertEquals("""
                Refactoriza la clase `p.Shop` para que los valores de abajo queden dentro de sus umbrales, sin \
                cambiar lo que hace.

                Está en `src/p/Shop.java`, de la línea 1210 a la 1212.

                Sus valores fuera de umbral:
                - Acoplamiento entre objetos: 30 (aviso > 13, error > 20). Número de clases con las que está \
                acoplada esta clase: las que usa y las que la usan.

                ```java
                int sell(int a) {
                    return a;
                }
                ```

                Condiciones:
                - Conserva el comportamiento, con sus excepciones y sus efectos secundarios, y la API pública.
                - Mejor si extraes métodos o clases con nombres que digan lo que hacen. Lo nuevo tiene que quedar \
                dentro de los mismos umbrales.
                - Si este código no tiene tests, propón antes los que comprueben lo que hace ahora.

                Para comprobar el resultado, pídeme los valores nuevos de Acoplamiento entre objetos: los calcula \
                Stau Metro.
                """, Languages.spanish(() -> AssistantPrompt.of(new PromptSubject(MetricLevel.CLASS, "p.Shop", SOURCE,
                List.of(value("class.cbo", 30, false)), false), false)));
    }

    public void testWhatAddsUpGoesUnderItsMetric() {
        final String prompt = Languages.english(() -> AssistantPrompt.of(method(SOURCE, false,
                value("method.cc", 22, true, "line 1211: +1, if", "line 1212: +1, while"),
                value("method.nbd", 6, true)), true));
        assertTrue(prompt, prompt.contains("""
                Number of independent paths through the method.
                  What adds up to it:
                  - line 1211: +1, if
                  - line 1212: +1, while
                - Nested Block Depth: 6"""));
    }

    // The tool measures a file alone, and does not have the values of the whole project
    public void testOnlyTheMetricsOfAFileAreCheckedWithTheTool() {
        final String prompt = Languages.english(() -> AssistantPrompt.of(new PromptSubject(MetricLevel.CLASS, "p.Shop",
                SOURCE, List.of(value("class.wmc", 60, true), value("class.cbo", 30, false)), false), true));
        assertTrue(prompt, prompt.endsWith("get the new values of Weighted Method Complexity with the tool "
                + "`get_file_code_metrics`, if you have it. If not, ask me for them: Stau Metro calculates them. "
                + "Ask me in any case for those of Coupling Between Objects, which need the whole project.\n"));
    }

    public void testItSaysThatTheCodeIsCutAndThatTheFileHasChanged() {
        final String prompt = Languages.english(() -> AssistantPrompt.of(method(
                new ElementSource("Shop.java", 10, 900, "java", CODE, 12, true), true, value("method.cc", 22, true)),
                true));
        assertTrue(prompt, prompt.contains("""
                The file has changed since these values were measured, so they may be different now.

                The code below is cut at line 12. Read the rest in the file, up to line 900.

                ```java
                """));
    }

    public void testCodeWithMarkdownFences() {
        final String code = "/**\n * ```\n * sell(1);\n * ```\n * and ````\n */\nString doc = \"```\";\n";
        final String prompt = Languages.english(() -> AssistantPrompt.of(method(
                new ElementSource("Shop.kt", 1, 7, "kotlin", code, 7, false), false, value("method.cc", 22, true)),
                false));
        assertTrue(prompt, prompt.contains("\n\n`````kotlin\n" + code + "`````\n\n"));
    }

    public void testANameWithBackticks() {
        assertEquals("`p.Shop.sell(int)`", MarkdownCode.span("p.Shop.sell(int)"));
        assertEquals("`` a`b ``", MarkdownCode.span("a`b"));
        assertEquals("``` `a``b` ```", MarkdownCode.span("`a``b`"));
        assertEquals("```java\n```", MarkdownCode.block("java", ""));
    }
}
