package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// `method.cint`, `method.cdisp`, `method.noav`, `method.laa` and `method.fdp` of the Kotlin rows (Lanza and
/// Marinescu), with values computed by hand.
public class KotlinLanzaMarinescuTest extends MetricTestCase {

    private int dirs;

    // each Kotlin source goes in a file of package p, in a directory of its own for each call
    private List<PsiFile> kotlin(String... sources) {
        final List<PsiFile> added = new ArrayList<>();
        dirs++;
        for (int i = 0; i < sources.length; i++) {
            added.add(myFixture.addFileToProject("d" + dirs + "/p/K" + i + ".kt", "package p\n" + sources[i] + "\n"));
        }
        return added;
    }

    private void assertValue(double expected, Metric metric, String key, List<PsiFile> files) {
        final Map<String, Double> values = calculate(metric, files);
        assertNotNull(metric.getId() + ": " + key + " has no value in " + values, values.get(key));
        assertEquals(metric.getId() + ": " + values, expected, values.get(key), 1e-9);
    }

    private void assertNoValue(Metric metric, String key, List<PsiFile> files) {
        final Map<String, Double> values = calculate(metric, files);
        assertFalse(metric.getId() + ": " + values, values.containsKey(key));
    }

    // ---------------------------------------------------------------- method.laa, method.fdp and method.noav

    public void testAFunctionThatEnviesTheDataOfTwoClasses() {
        final List<PsiFile> files = kotlin(
                "class Address(val street: String, val city: String)",
                "class Customer(val name: String, var address: Address) { fun greet() = \"Hello $name\" }",
                """
                class Order(private val total: Int) {
                    fun label(c: Customer, a: Address) = "" + c.name + c.address + a.street + a.city + total
                }
                """);
        final String label = "p.Order.label(Customer, Address)";
        // foreign: Customer.name, Customer.address, Address.street, Address.city; own: total
        assertValue(4, MethodMetrics.ACCESS_TO_FOREIGN_DATA, label, files);
        assertValue(2, MethodMetrics.FOREIGN_DATA_PROVIDERS, label, files);
        // 1 own / (1 own + 4 foreign)
        assertValue(0.2, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, label, files);
        // c, a, name, address, street, city, total
        assertValue(7, MethodMetrics.NUM_ACCESSED_VARIABLES, label, files);
    }

    public void testTheCompanionIsOwnAndATopLevelPropertyIsOfTheFileClass() {
        final List<PsiFile> files = kotlin("""
                var counter = 0
                class Box(var size: Int) {
                    fun grow(other: Box) {
                        counter++
                        size += other.size + LIMIT + created
                    }
                    companion object { const val LIMIT = 3; var created = 0 }
                }
                """);
        final String grow = "p.Box.grow(Box)";
        // own: size (this one's and other's are one attribute) and created, of the companion, which stands for Box;
        // foreign: counter, of the file class p.K0Kt; LIMIT is a constant
        assertValue(2.0 / 3, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, grow, files);
        assertValue(1, MethodMetrics.FOREIGN_DATA_PROVIDERS, grow, files);
        // other, counter, size and created
        assertValue(4, MethodMetrics.NUM_ACCESSED_VARIABLES, grow, files);
    }

    public void testEveryKindOfLocalVariableIsAVariableAndADeclarationAloneIsNoUse() {
        final List<PsiFile> files = kotlin("""
                class Duo(val first: Int, val second: Int) {
                    operator fun component1() = first
                    operator fun component2() = second
                }
                fun each(xs: Array<Int>, f: (Int) -> Unit) { for (x in xs) f(x) }
                class V {
                    fun m(xs: Array<Int>, block: () -> Unit, unused: Int): Int {
                        var sum = 0
                        val declared = 1
                        val (a, b) = Duo(1, 2)
                        for (x in xs) { sum += x }
                        each(xs) { sum += it }
                        each(xs) { y -> sum += y }
                        try { block() } catch (e: Exception) { sum += e.hashCode() }
                        return sum + a + b
                    }
                }
                """);
        // xs, block (called), sum, a, b, x, the it of the first lambda, y and e; not unused nor declared
        assertValue(9, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.V.m(Array<Int>, () -> Unit, Int)", files);
    }

    public void testThePropertiesOfTheStandardLibraryAreNotVariables() {
        final List<PsiFile> files = kotlin("class T { fun m(s: String, xs: Array<Int>) = s.length + xs.size }");
        // s and xs; not String.length nor Array.size, of the standard library (as String.length() in Java)
        assertValue(2, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.T.m(String, Array<Int>)", files);
        assertNoValue(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, "p.T.m(String, Array<Int>)", files);
    }

    public void testTheInitRowUsesTheParametersOfThePrimaryConstructor() {
        final List<PsiFile> files = kotlin(
                "class Customer(val name: String)",
                "class R(c: Customer) { val n = c.name }");
        // c and Customer.name; n is declared, not named
        assertValue(2, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.R.<init>(Customer)", files);
        assertValue(1, MethodMetrics.FOREIGN_DATA_PROVIDERS, "p.R.<init>(Customer)", files);
        // 0 own / (0 own + 1 foreign)
        assertValue(0, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, "p.R.<init>(Customer)", files);
    }

    // ---------------------------------------------------------------- method.cint and method.cdisp

    public void testTheDistinctForeignOperationsAndTheirClasses() {
        final List<PsiFile> files = kotlin("""
                class Service { val name = "s"; fun a() {}; fun b() {}; fun b(times: Int) {} }
                class Repo { fun save() {}; companion object { fun create() = Repo() } }
                fun Service.extra() {}
                """, """
                open class ClientBase { fun inherited() {} }
                class Client : ClientBase() {
                    fun helper() {}
                    fun m(s: Service, r: Repo) {
                        s.a(); s.a(); s.b(); s.b(1)
                        s.name
                        r.save(); Repo.create()
                        Repo()
                        helper(); inherited()
                        s.extra()
                        val task = { s.a() }
                        val reference = r::save
                        fun local() {}
                        local()
                    }
                }
                """);
        final String m = "p.Client.m(Service, Repo)";
        // Service.a, Service.b(), Service.b(Int), Repo.save, Repo.Companion.create and the extension extra; not the
        // property name (data), the constructor, the own, inherited and local functions nor the reference r::save
        assertValue(6, MethodMetrics.COUPLING_INTENSITY, m, files);
        // 3 classes (Service, Repo with its companion, and p.K0Kt of the extension) / 6 operations
        assertValue(0.5, MethodMetrics.COUPLING_DISPERSION, m, files);
    }

    public void testAJavaGetterIsDataAndAJavaMethodAnOperation() {
        final List<PsiFile> files = new ArrayList<>(kotlin(
                "class K { fun m(p: JPerson) { p.name; p.getName(); p.greet() } }"));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JPerson.java", """
                package p;
                public class JPerson {
                    private String name;
                    public String getName() { return name; }
                    public void greet() { }
                }
                """));
        final String m = "p.K.m(JPerson)";
        // greet; getName is the getter of name, read twice
        assertValue(1, MethodMetrics.COUPLING_INTENSITY, m, files);
        assertValue(1, MethodMetrics.COUPLING_DISPERSION, m, files);
        assertValue(1, MethodMetrics.ACCESS_TO_FOREIGN_DATA, m, files);
        assertValue(1, MethodMetrics.FOREIGN_DATA_PROVIDERS, m, files);
        assertValue(0, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, m, files);
        // p and name
        assertValue(2, MethodMetrics.NUM_ACCESSED_VARIABLES, m, files);
    }

    public void testAFunctionThatCallsNoForeignOperationHasNoDispersion() {
        final List<PsiFile> files = kotlin("class A { fun a() { b() }; fun b() {} }");
        assertValue(0, MethodMetrics.COUPLING_INTENSITY, "p.A.a()", files);
        assertNoValue(MethodMetrics.COUPLING_DISPERSION, "p.A.a()", files);
        assertNoValue(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, "p.A.a()", files);
    }

    // ---------------------------------------------------------------- all five

    public void testAnAbstractFunctionHasNoValue() {
        final List<PsiFile> files = kotlin("abstract class A { abstract fun m(s: String): Int }");
        for (final Metric metric : List.of(MethodMetrics.COUPLING_INTENSITY, MethodMetrics.COUPLING_DISPERSION,
                MethodMetrics.NUM_ACCESSED_VARIABLES, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES,
                MethodMetrics.FOREIGN_DATA_PROVIDERS)) {
            assertNoValue(metric, "p.A.m(String)", files);
        }
    }
}
