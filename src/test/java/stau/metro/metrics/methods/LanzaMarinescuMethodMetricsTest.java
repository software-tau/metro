package stau.metro.metrics.methods;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.psi.ForeignData;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `method.cint`, `method.cdisp`, `method.noav`, `method.laa` and `method.fdp` of Java methods (Lanza and
/// Marinescu), with values computed by hand.
public class LanzaMarinescuMethodMetricsTest extends MetricTestCase {

    private static final String CUSTOMER = """
            class Customer {
                String name;
                Address address;
                Address getAddress() { return address; }
                String greet() { return "Hello " + name; }
            }
            """;

    private static final String ADDRESS = """
            class Address {
                String street;
                String city;
                String getCity() { return city; }
                String format() { return street + ", " + city; }
            }
            """;

    private static final String SERVICE = """
            class Service {
                String name;
                void a() { }
                void b() { }
                void b(int times) { }
                String getName() { return name; }
            }
            """;

    private static final String REPO = """
            class Repo {
                void save() { }
                void flush() { }
                static Repo create() { return new Repo(); }
            }
            """;

    private void assertValue(double expected, String key, Map<String, Double> values) {
        assertNotNull(key + " has no value in " + values, values.get(key));
        assertEquals(values.toString(), expected, values.get(key), 1e-9);
    }

    private Map<String, Double> values(Metric metric, List<PsiFile> files) {
        return calculate(metric, files);
    }

    // ---------------------------------------------------------------- method.laa, method.fdp and method.noav

    public void testAMethodThatEnviesTheDataOfTwoClasses() {
        final List<PsiFile> files = addClasses(CUSTOMER, ADDRESS, """
                class Order {
                    private int total;
                    String label(Customer c, Address a) {
                        return c.name + c.getAddress() + c.address + a.street + a.getCity() + total;
                    }
                }
                """);
        // foreign: Customer.name, Customer.address (the field and its getter), Address.street, Address.city (through
        // its getter); own: total
        assertValue(4, "Order.label", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA, files));
        assertValue(2, "Order.label", values(MethodMetrics.FOREIGN_DATA_PROVIDERS, files));
        // 1 own / (1 own + 4 foreign)
        assertValue(0.2, "Order.label", values(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, files));
        // c, a, name, address, street, city, total
        assertValue(7, "Order.label", values(MethodMetrics.NUM_ACCESSED_VARIABLES, files));
    }

    public void testInheritedDataIsOwnAndTheStandardLibraryAndConstantsAreNeither() {
        final List<PsiFile> files = addClasses(CUSTOMER,
                "class Base { protected int base; }",
                """
                class Sub extends Base {
                    static final int LIMIT = 3;
                    int own;
                    void print(Customer c) { System.out.println(base + own + LIMIT + c.name); }
                }
                """);
        // own: base, own; foreign: Customer.name; System.out is of the standard library and LIMIT a constant
        assertValue(2.0 / 3, "Sub.print", values(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, files));
        assertValue(1, "Sub.print", values(MethodMetrics.FOREIGN_DATA_PROVIDERS, files));
        // c, base, own and name; not LIMIT nor System.out
        assertValue(4, "Sub.print", values(MethodMetrics.NUM_ACCESSED_VARIABLES, files));
    }

    public void testAReferenceToAGetterIsAnAccessToItsAttributeAndNoOperation() {
        final List<PsiFile> files = addClasses(
                "class Person { private String name; String getName() { return name; } }",
                """
                class R {
                    Object m() { java.util.function.Function<Person, String> f = Person::getName; return f; }
                }
                """);
        assertValue(1, "R.m", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA, files));
        assertValue(1, "R.m", values(MethodMetrics.FOREIGN_DATA_PROVIDERS, files));
        assertValue(0, "R.m", values(MethodMetrics.COUPLING_INTENSITY, files));
    }

    public void testAMethodWithoutAttributesHasNoLocality() {
        final List<PsiFile> files = addClasses("class Calc { int twice(int x) { return x * 2; } }");
        assertFalse(values(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, files).containsKey("Calc.twice"));
        assertValue(0, "Calc.twice", values(MethodMetrics.FOREIGN_DATA_PROVIDERS, files));
        assertValue(1, "Calc.twice", values(MethodMetrics.NUM_ACCESSED_VARIABLES, files));
    }

    public void testANestedClassProvidesForeignDataAndAnAnonymousClassOwnData() {
        final List<PsiFile> files = addClasses("""
                class Outer {
                    int count;
                    class Inner {
                        int size;
                        Runnable task() {
                            return new Runnable() {
                                int ticks;
                                public void run() { ticks++; size++; count++; }
                            };
                        }
                    }
                }
                """);
        // measured against Outer.Inner: ticks (of the anonymous class inside it) and size are own, count of the
        // enclosing class is foreign
        assertValue(2.0 / 3, "Outer.Inner.task", values(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, files));
        assertValue(1, "Outer.Inner.task", values(MethodMetrics.FOREIGN_DATA_PROVIDERS, files));
        assertValue(3, "Outer.Inner.task", values(MethodMetrics.NUM_ACCESSED_VARIABLES, files));
    }

    // As Array.size and Array.clone() of Kotlin: length and clone() of an array are of no class of the design
    public void testTheLengthOfAnArrayIsNotAnAttribute() {
        final List<PsiFile> files = addClasses(SERVICE, """
                class Sums {
                    int own;
                    static int sum(int[] a) { int s = 0; for (int i = 0; i < a.length; i++) s += a[i]; return s; }
                    int scaled(int[] a) { return own * a.length; }
                    int named(Service[] services) { return services[0].name.length() + services.length; }
                }
                """);
        final Map<String, Double> foreign = values(MethodMetrics.ACCESS_TO_FOREIGN_DATA, files);
        assertValue(0, "Sums.sum", foreign);
        assertValue(0, "Sums.scaled", foreign);
        // Service.name
        assertValue(1, "Sums.named", foreign);
        final Map<String, Double> providers = values(MethodMetrics.FOREIGN_DATA_PROVIDERS, files);
        assertValue(0, "Sums.sum", providers);
        assertValue(0, "Sums.scaled", providers);
        assertValue(1, "Sums.named", providers);
        final Map<String, Double> locality = values(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, files);
        assertFalse(locality.toString(), locality.containsKey("Sums.sum"));
        assertValue(1, "Sums.scaled", locality);
        assertValue(0, "Sums.named", locality);
        final Map<String, Double> variables = values(MethodMetrics.NUM_ACCESSED_VARIABLES, files);
        // a, s and i; a and own; services and name
        assertValue(3, "Sums.sum", variables);
        assertValue(2, "Sums.scaled", variables);
        assertValue(2, "Sums.named", variables);
    }

    public void testTheMembersOfAnArrayInAnInterfaceARecordAndAnEnum() {
        final List<PsiFile> files = addClasses(
                "interface Sized { default int size(int[] a) { return a.length + a.clone().length; } }",
                "record Cells(int[] cells) { int size() { return cells.length + cells.clone().length; } }",
                "enum Kind { ONE; int size(int[] a) { return a.length + a.clone().length; } }");
        for (final Metric metric : List.of(MethodMetrics.ACCESS_TO_FOREIGN_DATA, MethodMetrics.FOREIGN_DATA_PROVIDERS,
                MethodMetrics.COUPLING_INTENSITY)) {
            final Map<String, Double> values = values(metric, files);
            assertValue(0, "Sized.size", values);
            assertValue(0, "Cells.size", values);
            assertValue(0, "Kind.size", values);
        }
        // the component of the record is its own
        assertEquals(Map.of("Cells.size", 1.0), values(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, files));
        assertEquals(Map.of(), values(MethodMetrics.COUPLING_DISPERSION, files));
        assertEquals(Map.of("Sized.size", 1.0, "Cells.size", 1.0, "Kind.size", 1.0),
                values(MethodMetrics.NUM_ACCESSED_VARIABLES, files));
    }

    public void testEveryKindOfLocalVariableIsAVariableAndADeclarationAloneIsNoUse() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_ACCESSED_VARIABLES, """
                class V {
                    int field;
                    int m(int a, int unused, java.util.List<Object> xs) {
                        int declared = 0;
                        int sum = a;
                        for (Object x : xs) {
                            if (x instanceof String s) sum += s.length();
                        }
                        try { sum += field; } catch (RuntimeException e) { sum += e.hashCode(); }
                        java.util.function.IntUnaryOperator f = y -> y + 1;
                        return f.applyAsInt(sum);
                    }
                }
                """);
        // a, sum, xs, x, s, field, e, y and f; not unused nor declared, which are never named
        assertValue(9, "V.m", values);
    }

    // ---------------------------------------------------------------- method.cint and method.cdisp

    public void testTheDistinctForeignOperationsAndTheirClasses() {
        final List<PsiFile> files = addClasses(SERVICE, REPO,
                "class ClientBase { void inherited() { } }",
                """
                class Client extends ClientBase {
                    void helper() { }
                    void m(Service s, Repo r) {
                        s.a();
                        s.a();
                        s.b();
                        s.b(1);
                        s.getName();
                        r.save();
                        Repo.create();
                        new Repo();
                        helper();
                        inherited();
                        super.inherited();
                        "x".length();
                        java.util.Collections.emptyList();
                        Runnable task = () -> s.a();
                        Runnable reference = r::flush;
                    }
                }
                """);
        // Service.a, Service.b(), Service.b(int), Repo.save, Repo.create; not the getter getName (data), the
        // constructor, the own and inherited methods, the standard library nor the method reference r::flush
        assertValue(5, "Client.m", values(MethodMetrics.COUPLING_INTENSITY, files));
        // 2 classes (Service, Repo) / 5 operations
        assertValue(0.4, "Client.m", values(MethodMetrics.COUPLING_DISPERSION, files));
    }

    public void testTheEnclosingClassIsForeignAndAnAnonymousClassIsOwn() {
        final List<PsiFile> files = addClasses(SERVICE, """
                class Outer {
                    void outerOp() { }
                    class Inner {
                        void m(Service s) {
                            outerOp();
                            new Runnable() {
                                public void run() { s.b(); local(); }
                                void local() { }
                            }.run();
                        }
                    }
                }
                """);
        // Outer.outerOp and Service.b, from the code of the anonymous class too; local() and run() are of the
        // anonymous class, which is part of the code of Outer.Inner
        assertValue(2, "Outer.Inner.m", values(MethodMetrics.COUPLING_INTENSITY, files));
        // 2 classes / 2 operations
        assertValue(1, "Outer.Inner.m", values(MethodMetrics.COUPLING_DISPERSION, files));
    }

    public void testAMethodThatCallsNoForeignOperationHasNoDispersion() {
        final List<PsiFile> files = addClasses("class A { void a() { b(); } void b() { } }");
        assertValue(0, "A.a", values(MethodMetrics.COUPLING_INTENSITY, files));
        assertFalse(values(MethodMetrics.COUPLING_DISPERSION, files).containsKey("A.a"));
    }

    public void testCloningAnArrayIsNotAForeignOperation() {
        final List<PsiFile> files = addClasses(SERVICE, """
                class Copies {
                    int[] copy(int[] a) { return a.clone(); }
                    int[] copyAndCall(int[] a, Service s) { s.a(); s.b(); return a.clone(); }
                }
                """);
        final Map<String, Double> intensity = values(MethodMetrics.COUPLING_INTENSITY, files);
        assertValue(0, "Copies.copy", intensity);
        // Service.a and Service.b
        assertValue(2, "Copies.copyAndCall", intensity);
        final Map<String, Double> dispersion = values(MethodMetrics.COUPLING_DISPERSION, files);
        assertFalse(dispersion.toString(), dispersion.containsKey("Copies.copy"));
        assertValue(0.5, "Copies.copyAndCall", dispersion);
    }

    public void testAnInheritedOperationBelongsToTheClassThatDeclaresIt() {
        final List<PsiFile> files = addClasses(SERVICE,
                "class SpecialService extends Service { void c() { } }",
                "class User { void m(SpecialService s) { s.a(); s.c(); } }");
        // Service.a and SpecialService.c: 2 classes / 2 operations
        assertValue(2, "User.m", values(MethodMetrics.COUPLING_INTENSITY, files));
        assertValue(1, "User.m", values(MethodMetrics.COUPLING_DISPERSION, files));
    }

    public void testADefaultMethodIsAnOperationAndARecordAccessorIsData() {
        final List<PsiFile> files = addClasses(
                "interface Shape { double area(); default String describe() { return \"area \" + area(); } }",
                "record Point(int x, int y) { int sum() { return x + y; } }",
                "class Painter { String paint(Shape s, Point p) { return s.describe() + p.x() + p.y() + p.sum(); } }");
        // operations: the default method Shape.describe and Point.sum; x() and y() are the accessors of the record
        assertValue(2, "Painter.paint", values(MethodMetrics.COUPLING_INTENSITY, files));
        // 2 classes / 2 operations
        assertValue(1, "Painter.paint", values(MethodMetrics.COUPLING_DISPERSION, files));
        // the components x and y, of Point
        assertValue(2, "Painter.paint", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA, files));
        assertValue(1, "Painter.paint", values(MethodMetrics.FOREIGN_DATA_PROVIDERS, files));
        assertValue(0, "Painter.paint", values(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, files));
        // s, p, x and y
        assertValue(4, "Painter.paint", values(MethodMetrics.NUM_ACCESSED_VARIABLES, files));
        // area() is of the interface itself
        assertValue(0, "Shape.describe", values(MethodMetrics.COUPLING_INTENSITY, files));
    }

    public void testTheAccessesAndTheOperationsOfAMethodAreWorkedOutOncePerRun() {
        final PsiFile file = addClasses(CUSTOMER).get(0);
        final PsiMethod greet = ((PsiJavaFile) file).getClasses()[0].findMethodsByName("greet", false)[0];
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final ForeignData.Accesses accesses = ForeignData.accessesOfMethod(greet, context);
        assertSame(accesses, ForeignData.accessesOfMethod(greet, context));
        assertEquals(ForeignData.accessesOfMethod(greet), accesses);
        assertSame(ForeignOperations.of(greet, context), ForeignOperations.of(greet, context));
    }

    // ---------------------------------------------------------------- all five

    public void testAnAbstractMethodHasNoValue() {
        final List<PsiFile> files = addClasses("abstract class A { abstract int m(String s); }");
        for (final Metric metric : List.of(MethodMetrics.COUPLING_INTENSITY, MethodMetrics.COUPLING_DISPERSION,
                MethodMetrics.NUM_ACCESSED_VARIABLES, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES,
                MethodMetrics.FOREIGN_DATA_PROVIDERS)) {
            assertFalse(metric.getId(), values(metric, files).containsKey("A.m"));
        }
    }
}
