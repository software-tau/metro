package stau.metro.metrics.classes;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.testutil.GeneratedMembers;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.RecordingResultSink;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// TCC, LCC, LCOM-HS and LCOM4 of Java classes, with the values worked out by hand, so that the way the four metrics
/// share the analysis of a class cannot change them. The metrics are measured one at a time and together in a
/// run; both must give the same values.
public class JavaCohesionValuesTest extends MetricTestCase {

    // Fields: balance 0, rate 1, unused 2, owner 3. Methods, in order, with the fields they use, through the methods of
    // the class they call too: getBalance {0}, deposit {0} (calls log), interest {0, 1}, who {3}, run {1, 3} (a lambda
    // and an anonymous class), viaRef {1} (a method reference to twice), log {0} and twice {1}, both private, shared
    // {} (reads a field of the inner class). The constructor and toString are left out; Inner is measured on its own.
    private static final String ACCOUNT = """
            class Account {
                int balance;
                int rate;
                int unused;
                String owner;
                Account() { balance = 1; }
                public int getBalance() { return balance; }
                public void deposit(int x) { balance += x; log(); }
                public int interest() { return balance * rate; }
                public String who() { return owner; }
                public void run() {
                    Runnable r = () -> rate++;
                    r.run();
                    new Object() { int f() { return owner.length(); } };
                }
                public int viaRef() { return java.util.stream.Stream.of(1).map(this::twice).findFirst().get(); }
                private void log() { System.out.println(balance); }
                private int twice(int v) { return v * rate; }
                int shared() { return new Inner().z; }
                @Override public String toString() { return owner; }
                static class Inner { int z; void touch() { z++; } }
            }
            """;

    private static final String NO_FIELDS = """
            class NoFields {
                void a() { b(); }
                void b() { a(); }
                void c() { System.out.println(); }
            }
            """;

    public void testTightClassCohesion() {
        final Map<String, Double> values = calculate(ClassMetrics.TIGHT_CLASS_COHESION, ACCOUNT, NO_FIELDS);
        // 7 visible methods, 21 pairs: getBalance-deposit, getBalance-interest, deposit-interest, interest-run,
        // interest-viaRef, run-viaRef, who-run
        assertEquals(7.0 / 21, values.get("Account"), 1e-12);
        assertNull(values.get("NoFields"));
        assertNull(values.get("Account.Inner"));
    }

    public void testLooseClassCohesion() {
        final Map<String, Double> values = calculate(ClassMetrics.LOOSE_CLASS_COHESION, ACCOUNT, NO_FIELDS);
        // all the visible methods but shared are in one chain: 6 methods, 15 pairs of 21
        assertEquals(15.0 / 21, values.get("Account"), 1e-12);
        assertNull(values.get("NoFields"));
    }

    public void testLackOfCohesionOfHendersonSellers() {
        final Map<String, Double> values =
                calculate(ClassMetrics.LACK_OF_COHESION_HENDERSON_SELLERS, ACCOUNT, NO_FIELDS);
        // the 9 methods use 1 + 1 + 2 + 1 + 2 + 1 + 1 + 1 + 0 = 10 attributes in all, of 4: (9 - 10 / 4) / 8
        assertEquals(0.8125, values.get("Account"), 1e-12);
        assertNull(values.get("NoFields"));
    }

    public void testLackOfCohesionOfMethods() {
        final Map<String, Double> values = calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS, ACCOUNT, NO_FIELDS);
        // shared is alone; the other eight methods are linked by balance, rate, owner and the calls
        assertEquals(2.0, values.get("Account"));
        assertEquals(1.0, values.get("Account.Inner"));
        // a and b call each other, c is alone
        assertEquals(2.0, values.get("NoFields"));
    }

    // The cohesion of the only class of the files with the name, in the order TCC, LCC, LCOM-HS and LCOM4
    private List<Double> cohesionOf(String name, String... sources) {
        final List<PsiFile> files = addClasses(sources);
        return List.of(calculate(ClassMetrics.TIGHT_CLASS_COHESION, files).get(name),
                calculate(ClassMetrics.LOOSE_CLASS_COHESION, files).get(name),
                calculate(ClassMetrics.LACK_OF_COHESION_HENDERSON_SELLERS, files).get(name),
                calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS, files).get(name));
    }

    // a and b use x, and nothing uses y: the only pair shares a field, (2 - 1) / 1 and one cluster. The same whether
    // they name the component, call its accessor on this or on another record, or refer to it
    public void testAnImplicitAccessorOfARecordUsesTheFieldOfItsComponent() {
        final List<Double> expected = List.of(1.0, 1.0, 1.0, 1.0);
        assertEquals(expected, cohesionOf("ByField",
                "record ByField(int x, int y) { int a() { return x * 2; } int b() { return x + 1; } }"));
        assertEquals(expected, cohesionOf("ByAccessor",
                "record ByAccessor(int x, int y) { int a() { return x() * 2; } int b() { return this.x() + 1; } }"));
        assertEquals(expected, cohesionOf("ByOther",
                "record ByOther(int x, int y) { int a() { return x; } int b(ByOther o) { return o.x() + 1; } }"));
        assertEquals(expected, cohesionOf("ByReference", """
                record ByReference(int x, int y) {
                    int a() { return x; }
                    java.util.function.ToIntFunction<ByReference> b() { return ByReference::x; }
                }
                """));
    }

    public void testAccessorsOfDifferentComponentsLinkNothing() {
        // each field is used by one method: (2 - 1) / 1
        assertEquals(List.of(0.0, 0.0, 1.0, 2.0), cohesionOf("Apart",
                "record Apart(int x, int y) { int a() { return x() * 2; } int b() { return y() + 1; } }"));
    }

    // a written accessor is one more method of the record, visible: x, a and b use x, 3 pairs of 3; y is used by none,
    // (3 - 3 / 2) / 2
    public void testAWrittenAccessorOfARecordIsOneOfItsMethods() {
        assertEquals(List.of(1.0, 1.0, 0.75, 1.0), cohesionOf("Written", """
                record Written(int x, int y) {
                    public int x() { return x; }
                    int a() { return x() * 2; }
                    int b(Written o) { return o.x() + 1; }
                }
                """));
    }

    // Like the written ones, whatever their names, but they are none of the methods of the class: a, b and c use x, and
    // d uses y. 3 pairs of 6, (4 - (3 + 1) / 2) / 3 and two clusters
    public void testTheAccessorsThatNobodyWroteUseTheirField() {
        GeneratedMembers.addMethods(getTestRootDisposable(), "Generated", "public int getX() { return this.x; }",
                "public void setX(int x) { this.x = x; }", "public int x() { return this.x; }",
                "public int getY() { return this.y; }");
        assertEquals(List.of(0.5, 0.5, 2.0 / 3, 2.0), cohesionOf("Generated", """
                class Generated {
                    private int x;
                    private int y;
                    int a() { return getX() * 2; }
                    void b(Generated o) { o.setX(1); }
                    int c() { return x(); }
                    int d() { return getY(); }
                }
                """));
    }

    // toString, written or not, is left out of what the methods use, and so is the accessor of another class
    public void testTheBoilerplateThatNobodyWroteAndTheAccessorsOfOtherClassesLinkNothing() {
        GeneratedMembers.addMethods(getTestRootDisposable(), "Data", "public int getX() { return this.x; }",
                "public String toString() { return \"\" + this.x; }");
        assertEquals(List.of(0.0, 0.0, 2.0, 2.0), cohesionOf("Data",
                "class Data { private int x; String a() { return toString(); } String b() { return this.toString(); } }"));
        assertEquals(List.of(0.0, 0.0, 2.0, 2.0), cohesionOf("User",
                "class User { int x; int a(Data d) { return d.getX(); } int b(Data d) { return d.getX(); } }"));
    }

    // the metrics of a run share one context, and what they keep for the class in it: one pass per metric, all
    // over the same files with the same context, and the files in turn, as a run does
    public void testTheFourMetricsInOneRunGiveTheSameValues() {
        final List<PsiFile> files = addClasses(ACCOUNT, NO_FIELDS);
        final List<Metric> metrics = List.of(ClassMetrics.TIGHT_CLASS_COHESION, ClassMetrics.LOOSE_CLASS_COHESION,
                ClassMetrics.LACK_OF_COHESION_HENDERSON_SELLERS, ClassMetrics.LACK_OF_COHESION_OF_METHODS);
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final List<RecordingResultSink> sinks = new ArrayList<>();
        final List<MetricPass> passes = new ArrayList<>();
        for (final Metric metric : metrics) {
            final RecordingResultSink sink = new RecordingResultSink();
            final MetricPass pass = MetricPass.of(metric);
            pass.prepare(context);
            pass.begin(sink, context);
            sinks.add(sink);
            passes.add(pass);
        }
        for (final PsiFile file : files) {
            for (final MetricPass pass : passes) {
                pass.processFile(file, FileElements.of(file));
            }
        }
        passes.forEach(MetricPass::end);
        assertEquals(7.0 / 21, sinks.get(0).getValues().get("Account"), 1e-12);
        assertEquals(15.0 / 21, sinks.get(1).getValues().get("Account"), 1e-12);
        assertEquals(0.8125, sinks.get(2).getValues().get("Account"), 1e-12);
        assertEquals(2.0, sinks.get(3).getValues().get("Account"));
        assertEquals(1.0, sinks.get(3).getValues().get("Account.Inner"));
        assertEquals(2.0, sinks.get(3).getValues().get("NoFields"));
        assertNull(sinks.get(0).getValues().get("NoFields"));
    }
}
