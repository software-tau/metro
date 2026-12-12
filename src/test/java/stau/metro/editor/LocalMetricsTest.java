package stau.metro.editor;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.ModernFixture;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// The metrics the editor computes ([LocalMetrics]) and their values ([FileValues]): the editor gives each element the
/// value a run gives it, in Java and in Kotlin, and keeps the values of a file until the file changes.
public class LocalMetricsTest extends MetricTestCase {

    static final String JAVA = """
            package p;

            import java.util.List;

            /** A shop. */
            public class Shop {
                /** The stock. */
                private int stock;
                private String name;
                static final int LIMIT = 10;

                public Shop(int stock) { this.stock = stock; }

                /**
                 * Takes some.
                 * @param n how many
                 */
                @Deprecated
                public int take(int n, boolean partial) throws IllegalStateException {
                    // TODO check the limit
                    if (n <= 0 || n > LIMIT) {
                        return 0;
                    }
                    int taken = 0;
                    for (int i = 0; i < n; i++) {
                        if (stock == 0) {
                            if (!partial) throw new IllegalStateException("empty");
                            break;
                        }
                        stock--;
                        taken++;
                    }
                    try {
                        Object o = name;
                        String s = (String) o;
                        assert s != null;
                    } catch (RuntimeException e) {
                        return -1;
                    }
                    return taken;
                }

                abstract static class Base<T> {
                    abstract T make();
                    void run(List<T> out) { while (out.size() < 3) { out.add(make()); } }
                }

                String describe() {
                    Runnable r = () -> { if (stock > 1) System.out.println(stock); };
                    r.run();
                    return name == null ? "?" : name + stock;
                }
            }

            interface Pricing {
                /** The base. */
                int BASE = 1;
                /** The price. */
                int price(int n);
                void reset();
            }
            """;

    static final String KOTLIN = """
            package p

            /** A shop. */
            class Shop(private var stock: Int) {
                private val name: String? = null

                constructor() : this(0) {
                    if (stock > 0) stock = 0
                }

                /** Takes some. */
                fun take(n: Int, partial: Boolean): Int {
                    // TODO check the limit
                    if (n <= 0 || n > LIMIT) {
                        return 0
                    }
                    var taken = 0
                    for (i in 0 until n) {
                        if (stock == 0) {
                            if (!partial) throw IllegalStateException("empty")
                            break
                        }
                        stock--
                        taken++
                    }
                    return try {
                        val s = name as String
                        taken + s.length
                    } catch (e: RuntimeException) {
                        -1
                    }
                }

                val label: String
                    get() {
                        return when {
                            stock > 10 -> "many"
                            stock > 0 -> "some"
                            else -> "none"
                        }
                    }

                companion object {
                    const val LIMIT = 10
                    fun create() = Shop(1)
                }
            }

            interface Pricing {
                /** The price. */
                fun price(n: Int): Int
                fun reset()
            }
            """;

    public void testEveryLocalMetricIsAMethodClassOrInterfaceMetricWithoutInputs() {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        assertEquals("no repeated ids", LocalMetrics.IDS.size(), Set.copyOf(LocalMetrics.IDS).size());
        for (final String id : LocalMetrics.IDS) {
            final Metric metric = repository.getMetric(id);
            assertNotNull(id + " is a registered metric", metric);
            assertTrue(id, Set.of(MetricLevel.METHOD, MetricLevel.CLASS, MetricLevel.INTERFACE)
                    .contains(metric.getLevel()));
            assertEquals(id + " declares no run input", List.of(), metric.getInputs());
            assertTrue(LocalMetrics.isLocal(metric));
        }
    }

    public void testMetricsThatNeedTheRestOfTheProjectAreNotLocal() {
        for (final String id : List.of("method.times-called", "method.times-called-product",
                "method.times-called-test", "method.overrides", "method.implementations", "class.dit", "class.noc",
                "class.subclasses", "class.interfaces-implemented", "class.noac", "class.noic", "class.nooc",
                "class.naic", "class.cso", "class.csa", "class.csoa", "class.cbo", "class.rfc", "class.mpc",
                "class.dependencies", "class.dependents", "class.cyclic-dependencies", "class.level-order",
                "class.test-methods", "class.test-assertions", "interface.iso", "interface.isoa",
                "interface.implementations", "interface.subinterfaces", "interface.cbo", "package.loc",
                "project.loc")) {
            assertFalse(id, LocalMetrics.isLocal(id));
        }
    }

    public void testJavaValuesAreThoseOfARun() {
        final PsiFile file = myFixture.addFileToProject("p/Shop.java", JAVA);
        final Set<String> withValues = assertSameValuesAsARun(file);
        // the fixture reaches most of the metrics: a broken computation would leave them all empty
        assertTrue(withValues.toString(), withValues.size() > LocalMetrics.IDS.size() * 3 / 4);
    }

    public void testModernJavaValuesAreThoseOfARun() {
        assertSameValuesAsARun(myFixture.addFileToProject("Modern.java", ModernFixture.SOURCE));
    }

    public void testKotlinValuesAreThoseOfARun() {
        final PsiFile file = myFixture.addFileToProject("p/Shop.kt", KOTLIN);
        final Set<String> withValues = assertSameValuesAsARun(file);
        assertTrue(withValues.toString(), withValues.containsAll(List.of("method.cc", "method.cognitive-complexity",
                "class.wmc", "method.ncloc", "class.ncloc", "interface.ncloc")));
    }

    public void testValuesAreKeptUntilTheFileChanges() {
        final PsiFile file = myFixture.configureByText("A.java", "class A { int m(boolean b) { return b ? 1 : 2; } }");
        final Metric cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final Map<PsiElement, Double> first = FileValues.of(file).of(List.of(cc)).get(cc);
        assertEquals(List.of(2.0), List.copyOf(first.values()));
        assertSame("the same version of the file reuses the values", first,
                FileValues.of(file).of(List.of(cc)).get(cc));

        final Document document = myFixture.getEditor().getDocument();
        WriteCommandAction.runWriteCommandAction(getProject(), () -> document.setText(
                "class A { int m(boolean b) { if (b) { return b ? 1 : 2; } return 0; } }"));
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();

        final Map<PsiElement, Double> second = FileValues.of(file).of(List.of(cc)).get(cc);
        assertNotSame(first, second);
        assertEquals(List.of(3.0), List.copyOf(second.values()));
    }

    // A failure is not kept for the version of the file: the next computation tries again, as the next pass of the daemon
    public void testAMetricThatFailsOnceHasItsValueTheNextTime() {
        final PsiFile file = myFixture.configureByText("A.java", "class A { int m(boolean b) { return b ? 1 : 2; } }");
        final Metric flaky = new FlakyMetric(MethodMetrics.CYCLOMATIC_COMPLEXITY, new IllegalStateException("flaky"));
        final Map<PsiElement, Double> first = FileValues.of(file).of(List.of(flaky)).get(flaky);
        assertEquals("no value for the failed computation", Map.of(), first);
        final Map<PsiElement, Double> second = FileValues.of(file).of(List.of(flaky)).get(flaky);
        assertEquals(List.of(2.0), List.copyOf(second.values()));
        assertSame("the value that worked is kept", second, FileValues.of(file).of(List.of(flaky)).get(flaky));
    }

    public void testAnIndexNotReadyFailureIsNotKept() {
        final PsiFile file = myFixture.configureByText("A.java", "class A { int m(boolean b) { return b ? 1 : 2; } }");
        final Metric dumb = new FlakyMetric(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                IndexNotReadyException.create());
        final Metric other = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;
        final Map<Metric, Map<PsiElement, Double>> first = FileValues.of(file).of(List.of(dumb, other));
        assertEquals(Map.of(), first.get(dumb));
        final Map<Metric, Map<PsiElement, Double>> second = FileValues.of(file).of(List.of(dumb, other));
        assertEquals(List.of(2.0), List.copyOf(second.get(dumb).values()));
        assertEquals(List.of(2.0), List.copyOf(second.get(other).values()));
    }

    public void testANonLocalMetricHasNoValues() {
        final PsiFile file = myFixture.configureByText("A.java", "class A { void m() {} void n() { m(); } }");
        final Map<Metric, Map<PsiElement, Double>> values = FileValues.of(file)
                .of(List.of(MethodMetrics.NUM_TIMES_CALLED, ClassMetrics.DEPTH_OF_INHERITANCE));
        assertEquals(Map.of(), values.get(MethodMetrics.NUM_TIMES_CALLED));
        assertEquals(Map.of(), values.get(ClassMetrics.DEPTH_OF_INHERITANCE));
    }

    public void testRowsAreInTheOrderOfTheFile() {
        final PsiFile file = myFixture.configureByText("A.java", """
                class A {
                    void first() {}
                    static class B { void inner() {} }
                    void last() {}
                }
                """);
        final List<PsiElement> rows = FileValues.rows(FileValues.of(file)
                .of(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY)));
        final List<String> names = rows.stream()
                .map(row -> ((com.intellij.psi.PsiNamedElement) row).getName())
                .toList();
        assertEquals(List.of("A", "first", "B", "inner", "last"), names);
    }

    // Every local metric through FileValues and through a pass of a run over the file: the same elements with the
    // same values. Both off the EDT, as the daemon and a run compute them (the Kotlin Analysis API refuses the EDT).
    // Returns the ids of the metrics with some value in the file
    private Set<String> assertSameValuesAsARun(PsiFile file) {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final List<Metric> metrics = new ArrayList<>();
        for (final String id : LocalMetrics.IDS) {
            metrics.add(repository.getMetric(id));
        }
        final Map<String, Map<String, Double>> editor = EditorTestSupport.inBackground(() -> {
            final Map<String, Map<String, Double>> described = new LinkedHashMap<>();
            FileValues.of(file).of(metrics).forEach((metric, values) -> described.put(metric.getId(), describe(values)));
            return described;
        });
        final Set<String> withValues = new TreeSet<>();
        for (final Metric metric : metrics) {
            final Map<String, Double> run = EditorTestSupport.inBackground(() -> describe(runValues(metric, file)));
            assertEquals(metric.getId(), run, editor.get(metric.getId()));
            if (!run.isEmpty()) {
                withValues.add(metric.getId());
            }
        }
        return withValues;
    }

    private Map<PsiElement, Double> runValues(Metric metric, PsiFile file) {
        final Map<PsiElement, Double> values = new IdentityHashMap<>();
        final ResultSink sink = new ResultSink() {
            @Override
            public void record(@NotNull Metric m, @NotNull Object element, double value) {
                values.put((PsiElement) element, value);
            }

            @Override
            public void record(@NotNull Metric m, @NotNull Object element, double numerator, double denominator) {
                if (denominator != 0.0) {
                    values.put((PsiElement) element, numerator / denominator);
                }
            }

            @Override
            public void record(@NotNull Metric m, @NotNull String key, @NotNull PsiElement element,
                               double numerator, double denominator) {
                if (denominator != 0.0) {
                    values.put(element, numerator / denominator);
                }
            }
        };
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final MetricPass pass = MetricPass.of(metric);
        pass.prepare(context);
        pass.begin(sink, context);
        pass.processFile(file, FileElements.of(file));
        pass.end();
        return values;
    }

    // The values by the offset and the text of the start of each element, comparable between two maps
    private static Map<String, Double> describe(Map<PsiElement, Double> values) {
        final Map<String, Double> described = new LinkedHashMap<>();
        values.entrySet().stream()
                .sorted(java.util.Comparator.comparingInt(entry -> entry.getKey().getTextRange().getStartOffset()))
                .forEach(entry -> described.put(entry.getKey().getTextRange().getStartOffset() + ":"
                        + entry.getKey().getClass().getSimpleName(), entry.getValue()));
        return described;
    }

    // A local metric (it borrows the id of the metric it wraps) whose first computation throws and the next ones do not
    private static final class FlakyMetric implements Metric {

        private final Metric delegate;
        private final RuntimeException failure;
        private boolean failed;

        private FlakyMetric(Metric delegate, RuntimeException failure) {
            this.delegate = delegate;
            this.failure = failure;
        }

        @Override
        public @NotNull String getId() {
            return delegate.getId();
        }

        @Override
        public @NotNull String getDisplayName() {
            return delegate.getDisplayName();
        }

        @Override
        public @NotNull String getAbbreviation() {
            return delegate.getAbbreviation();
        }

        @Override
        public @NotNull MetricLevel getLevel() {
            return delegate.getLevel();
        }

        @Override
        public @NotNull Aggregation getAggregation() {
            return delegate.getAggregation();
        }

        @Override
        public boolean isRecursive() {
            return delegate.isRecursive();
        }

        @Override
        public @NotNull MetricComputation createComputation() {
            if (!failed) {
                failed = true;
                throw failure;
            }
            return delegate.createComputation();
        }
    }
}
