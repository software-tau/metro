package stau.metro.metrics.classes;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `class.mutable-field-ratio` with its package, module and project twins, and `class.mutable-static-fields`, for
/// Java, with values computed by hand.
public class MutableFieldMetricsTest extends MetricTestCase {

    private static final String ACCOUNT = """
            package p;
            class Account {
                private final String id = "";
                private int balance;
                private final java.util.List<String> log = new java.util.ArrayList<>();
                private String owner;
                Runnable task = new Runnable() { int count; public void run() { } };
                static int created;
                static final int LIMIT = 3;
                private static final java.util.List<String> CACHE = new java.util.ArrayList<>();
                class Inner { int depth; }
            }
            """;

    private static final String COLOR = """
            package p;
            enum Color {
                RED, GREEN;
                private final int code = 0;
                private int hits;
                static int lookups;
            }
            """;

    private static final String POINT = "package p; record Point(int x, int y) { static int made; }";

    private void assertValue(double expected, Metric metric, String key, List<PsiFile> files) {
        final Map<String, Double> values = calculate(metric, files);
        assertNotNull(metric.getId() + ": " + key + " has no value in " + values, values.get(key));
        assertEquals(metric.getId() + ": " + values, expected, values.get(key), 1e-9);
    }

    private void assertNoValue(Metric metric, String key, List<PsiFile> files) {
        final Map<String, Double> values = calculate(metric, files);
        assertFalse(metric.getId() + ": " + values, values.containsKey(key));
    }

    public void testTheInstanceFieldsThatAreNotFinal() {
        final List<PsiFile> files = addClasses(ACCOUNT);
        // id, balance, log, owner and task; balance, owner and task are not final (log is final, whatever it holds);
        // the field of the anonymous class and those of the inner class are not of Account
        assertValue(0.6, ClassMetrics.MUTABLE_FIELD_RATIO, "p.Account", files);
        assertValue(1, ClassMetrics.MUTABLE_FIELD_RATIO, "p.Account.Inner", files);
        // created; not LIMIT nor CACHE, which are final
        assertValue(1, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Account", files);
        assertValue(0, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Account.Inner", files);
    }

    public void testEnumConstantsAndRecordComponents() {
        final List<PsiFile> files = addClasses(COLOR, POINT, "package p; record Empty() { }");
        // code and hits; the constants are static and final
        assertValue(0.5, ClassMetrics.MUTABLE_FIELD_RATIO, "p.Color", files);
        assertValue(1, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Color", files);
        // the components are final fields
        assertValue(0, ClassMetrics.MUTABLE_FIELD_RATIO, "p.Point", files);
        assertValue(1, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Point", files);
        assertNoValue(ClassMetrics.MUTABLE_FIELD_RATIO, "p.Empty", files);
        assertValue(0, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Empty", files);
    }

    public void testAClassWithoutInstanceFieldsAndAnInterface() {
        final List<PsiFile> files = addClasses("package p; class Util { static int calls; static void m() { } }",
                "package p; interface Limits { int MAX = 3; }");
        assertNoValue(ClassMetrics.MUTABLE_FIELD_RATIO, "p.Util", files);
        assertValue(1, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Util", files);
        // the constants of an interface are static and final, and an interface has no row of the class metrics
        assertNoValue(ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Limits", files);
        assertNoValue(ClassMetrics.MUTABLE_FIELD_RATIO, "p.Limits", files);
    }

    public void testThePackageTheModuleAndTheProjectAddUpTheFieldsOfTheirClasses() {
        final List<PsiFile> files = addClasses(ACCOUNT, COLOR, POINT,
                "package p; class Util { static int calls; }",
                "package q; class Stateless { static void m() { } }");
        // Account 3 of 5, Account.Inner 1 of 1, Color 1 of 2, Point 0 of 2: 5 of 10
        assertValue(0.5, PackageMetrics.MUTABLE_FIELD_RATIO, "p", files);
        assertNoValue(PackageMetrics.MUTABLE_FIELD_RATIO, "q", files);
        assertValue(0.5, ModuleMetrics.MUTABLE_FIELD_RATIO, getModule().getName(), files);
        final Map<String, Double> project = calculate(ProjectMetrics.MUTABLE_FIELD_RATIO, files);
        assertEquals(project.toString(), 1, project.size());
        assertEquals(0.5, project.values().iterator().next(), 1e-9);
    }

    public void testWithoutInstanceFieldsThereIsNoAggregateValue() {
        final List<PsiFile> files = addClasses("package q; class Stateless { static int calls; }");
        assertNoValue(PackageMetrics.MUTABLE_FIELD_RATIO, "q", files);
        assertNoValue(ModuleMetrics.MUTABLE_FIELD_RATIO, getModule().getName(), files);
    }
}
