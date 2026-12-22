package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.psi.KtDeclaration;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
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

    public void testTheInitRowUsesTheParametersOfThePrimaryConstructorAndWhatItInitializes() {
        final List<PsiFile> files = kotlin(
                "class Customer(val name: String)",
                "class R(c: Customer) { val n = c.name }");
        // c, Customer.name and n, which the initialization gives a value, as a Java constructor assigns its field
        assertValue(3, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.R.<init>(Customer)", files);
        assertValue(1, MethodMetrics.FOREIGN_DATA_PROVIDERS, "p.R.<init>(Customer)", files);
        assertValue(1, MethodMetrics.ACCESS_TO_FOREIGN_DATA, "p.R.<init>(Customer)", files);
        // 1 own (n) / (1 own + 1 foreign)
        assertValue(0.5, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, "p.R.<init>(Customer)", files);
        // the primary constructor of Customer gives name its value: name is its only variable
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.Customer.<init>(String)", files);
        assertValue(1, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, "p.Customer.<init>(String)", files);
    }

    public void testTheInitRowHasTheValuesOfItsJavaTwin() {
        final List<PsiFile> files = new ArrayList<>(kotlin(
                "class Entity(val a: Int, val b: Int, val c: Int, val d: Int, val e: Int, val f: Int)",
                """
                class Dto(src: Entity) {
                    val a = src.a; val b = src.b; val c = src.c
                    val d = src.d; val e = src.e
                    val f: Int
                    init { f = src.f }
                }
                """));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JDto.java", """
                package p;
                public class JDto {
                    private final int a, b, c, d, e, f;
                    public JDto(Entity src) {
                        a = src.getA(); b = src.getB(); c = src.getC();
                        d = src.getD(); e = src.getE(); f = src.getF();
                    }
                }
                """));
        final String kotlin = "p.Dto.<init>(Entity)";
        final String java = "p.JDto.JDto";
        // own: the 6 properties of Dto (5 initializers and the assignment of the init block); foreign: the 6 of Entity
        for (final String key : List.of(kotlin, java)) {
            assertValue(6, MethodMetrics.ACCESS_TO_FOREIGN_DATA, key, files);
            assertValue(1, MethodMetrics.FOREIGN_DATA_PROVIDERS, key, files);
            // 6 own / (6 own + 6 foreign)
            assertValue(0.5, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, key, files);
            // src, the 6 own and the 6 foreign attributes
            assertValue(13, MethodMetrics.NUM_ACCESSED_VARIABLES, key, files);
        }
    }

    public void testAnExtensionNamesItsReceiverAsTheJavaTwinNamesItsParameter() {
        final List<PsiFile> files = new ArrayList<>(kotlin("""
                class Customer(val name: String) { fun greet() = "hi" }
                fun Customer.d() = name
                fun Customer.e() = this.name + this@e.greet()
                fun Customer.call() = greet()
                fun Customer.answer() = 42
                """));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JUtil.java", """
                package p;
                public class JUtil {
                    public static String d(Customer c) { return c.getName(); }
                }
                """));
        // the receiver, used through the member name, and Customer.name, as c and name in Java
        assertValue(2, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Customer.d()", files);
        assertValue(2, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.JUtil.d", files);
        // the receiver, named by this and this@e, and Customer.name
        assertValue(2, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Customer.e()", files);
        assertValue(1, MethodMetrics.COUPLING_INTENSITY, "p.K0Kt.Customer.e()", files);
        // the receiver, used through the member function greet, a foreign operation of the file class
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Customer.call()", files);
        assertValue(1, MethodMetrics.COUPLING_INTENSITY, "p.K0Kt.Customer.call()", files);
        // a receiver that is never used is not accessed, as a parameter that is never named
        assertValue(0, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Customer.answer()", files);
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

    public void testAComputedPropertyAndAComputingJavaGetterAreOperationsAndAnOperatorIsNot() {
        final List<PsiFile> files = new ArrayList<>(kotlin("""
                class Person(val first: String) {
                    val full: String get() = first + "!"
                    val initials = first.take(1)
                    operator fun plus(other: Person) = this
                }
                class K { fun m(p: Person, j: JPerson) = (p + p).full + p.initials + j.fullName + j.name }
                """));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JPerson.java", """
                package p;
                public class JPerson {
                    private String name;
                    public String getName() { return name; }
                    public String getFullName() { return name + name; }
                }
                """));
        final String m = "p.K.m(Person, JPerson)";
        // Person.full, which has no state, and JPerson.getFullName, which is no accessor; not the operator plus,
        // which is not written as a call (as for class.rfc)
        assertValue(2, MethodMetrics.COUPLING_INTENSITY, m, files);
        // 2 classes / 2 operations
        assertValue(1, MethodMetrics.COUPLING_DISPERSION, m, files);
        // the data: Person.initials and JPerson.name
        assertValue(2, MethodMetrics.ACCESS_TO_FOREIGN_DATA, m, files);
        assertValue(2, MethodMetrics.FOREIGN_DATA_PROVIDERS, m, files);
        // p, j, initials and name; the operations are not variables
        assertValue(4, MethodMetrics.NUM_ACCESSED_VARIABLES, m, files);
    }

    public void testJavaCallingKotlinCountsItsFunctionsAndComputedPropertiesNotItsGetters() {
        final List<PsiFile> files = new ArrayList<>(kotlin("""
                class Account(val owner: String) {
                    val label: String get() = "#" + owner
                    var balance = 0
                    fun close() {}
                    companion object { fun open() = Account("x") }
                }
                fun Account.describe() = owner
                interface Greeter { fun greet() = "hi" }
                """));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JClient.java", """
                package p;
                public class JClient {
                    public void m(Account a, Greeter g) {
                        a.close();
                        a.getLabel();
                        a.setBalance(a.getBalance() + a.getOwner().length());
                        K0Kt.describe(a);
                        g.greet();
                    }
                    public Account make() { return Account.Companion.open(); }
                }
                """));
        final String m = "p.JClient.m";
        // close, the computed property label, the extension describe and the default function greet; getOwner,
        // getBalance and setBalance are of attributes (and String.length() is of the standard library)
        assertValue(4, MethodMetrics.COUPLING_INTENSITY, m, files);
        // Account (close, getLabel), the file class K0Kt and Greeter: 3 classes / 4 operations
        assertValue(0.75, MethodMetrics.COUPLING_DISPERSION, m, files);
        // owner and balance
        assertValue(2, MethodMetrics.ACCESS_TO_FOREIGN_DATA, m, files);
        assertValue(1, MethodMetrics.FOREIGN_DATA_PROVIDERS, m, files);
        assertValue(0, MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, m, files);
        // a, g, owner and balance
        assertValue(4, MethodMetrics.NUM_ACCESSED_VARIABLES, m, files);
        // the function of the companion object, which Java sees as the class Account.Companion
        assertValue(1, MethodMetrics.COUPLING_INTENSITY, "p.JClient.make", files);
    }

    public void testKotlinCallingADefaultMethodAndARecord() {
        final List<PsiFile> files = new ArrayList<>(kotlin(
                "class Painter { fun paint(s: Shape, p: Point) = s.describe() + p.x() + p.y() + p.sum() }"));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/Shape.java", """
                package p;
                public interface Shape { double area(); default String describe() { return "area " + area(); } }
                """));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/Point.java", """
                package p;
                public record Point(int x, int y) { public int sum() { return x + y; } }
                """));
        final String paint = "p.Painter.paint(Shape, Point)";
        // the default method describe and Point.sum; x() and y() are the accessors of the record, data
        assertValue(2, MethodMetrics.COUPLING_INTENSITY, paint, files);
        assertValue(2, MethodMetrics.ACCESS_TO_FOREIGN_DATA, paint, files);
        // s, p, x and y
        assertValue(4, MethodMetrics.NUM_ACCESSED_VARIABLES, paint, files);
    }

    public void testAHugeExpressionDoesNotOverflowTheStack() {
        final String sum = "a" + " + a".repeat(1_999);
        final List<PsiFile> files = kotlin("class Huge(val v: Int) { fun big(a: Int): Int = " + sum + " }");
        // a is a parameter, read from the tree and not resolved
        assertValue(0, MethodMetrics.ACCESS_TO_FOREIGN_DATA, "p.Huge.big(Int)", files);
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.Huge.big(Int)", files);
        assertValue(0, MethodMetrics.COUPLING_INTENSITY, "p.Huge.big(Int)", files);
    }

    public void testTheReceiverOfAnExtensionOfABuiltInTypeOrOfASubtype() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = new ArrayList<>(kotlin("""
                open class Animal(val age: Int)
                class Dog : Animal(1)
                fun String.shout() = uppercase()
                fun String.size() = length
                fun List<Int>.count() = size
                fun Any.text() = toString()
                fun Dog.old() = age > 10
                """));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JText.java", """
                package p;
                public class JText {
                    public static String shout(String s) { return s.toUpperCase(); }
                }
                """));
        // the receiver, through an extension of the standard library, as s in Java
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.String.shout()", files);
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.JText.shout", files);
        // the receiver, through a member of kotlin.String (length is of the standard library: no variable)
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.String.size()", files);
        // through a member of a supertype, Collection, and of Any
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.List<Int>.count()", files);
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Any.text()", files);
        // the receiver, through age, of the superclass Animal, and the attribute age
        assertValue(2, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Dog.old()", files);
    }

    public void testANameInALambdaWithAnotherReceiver() {
        final List<PsiFile> files = kotlin("""
                open class Animal(val age: Int)
                class Dog : Animal(1)
                class Customer(val name: String)
                class Other(val x: Int)
                fun <T, R> myWith(r: T, b: T.() -> R): R = r.b()
                fun <T> T.myRun(b: T.() -> Unit) { b() }
                fun Customer.pinned(other: Customer) = myWith(other) { name }
                fun Animal.pinnedSubtype(dog: Dog) = myWith(dog) { age }
                fun Customer.otherType(o: Other) = o.myRun { x }
                """);
        // known error: name binds to other, the receiver of the lambda, but the tree does not tell, and the receiver
        // of the extension counts: the receiver, other and name (Java would give 2: other and name)
        assertValue(3, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Customer.pinned(Customer)", files);
        // the same with a subtype: the receiver, dog and age
        assertValue(3, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Animal.pinnedSubtype(Dog)", files);
        // x is of Other, the receiver of the lambda, not of Customer: o and x
        assertValue(2, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.K0Kt.Customer.otherType(Other)", files);
    }

    public void testAPropertyWithoutStateIsAnOperationAndOneWithStateIsData() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = kotlin("""
                interface Shape { val sides: Int; val name: String get() = "shape" }
                val Shape.big: Boolean get() = sides > 4
                class Delegate { operator fun getValue(r: Any?, p: kotlin.reflect.KProperty<*>) = 1 }
                class Holder {
                    val counted: Int = 0
                        get() = field + 1
                    lateinit var late: String
                    val delegated: Int by Delegate()
                }
                """, """
                class User {
                    fun m(s: Shape, h: Holder) =
                        s.sides + s.name.length + (if (s.big) 1 else 0) + h.counted + h.late.length + h.delegated
                }
                """);
        final String m = "p.User.m(Shape, Holder)";
        // operations: the abstract property sides, the interface property name with a getter and the extension
        // property big (of the file class p.K0Kt); not counted, delegated nor late, which have state
        assertValue(3, MethodMetrics.COUPLING_INTENSITY, m, files);
        // 2 classes (Shape, p.K0Kt) / 3 operations
        assertValue(2.0 / 3, MethodMetrics.COUPLING_DISPERSION, m, files);
        // the data: counted, late and delegated, of Holder
        assertValue(3, MethodMetrics.ACCESS_TO_FOREIGN_DATA, m, files);
        assertValue(1, MethodMetrics.FOREIGN_DATA_PROVIDERS, m, files);
        // s, h, counted, late and delegated
        assertValue(5, MethodMetrics.NUM_ACCESSED_VARIABLES, m, files);
    }

    public void testReadingAndWritingAComputedPropertyAreTwoOperationsAsInJava() {
        final List<PsiFile> files = new ArrayList<>(kotlin("""
                class Temp {
                    var celsius = 0.0
                    var fahrenheit: Double
                        get() = celsius * 9 / 5 + 32
                        set(value) { celsius = (value - 32) * 5 / 9 }
                }
                class Heater {
                    fun warm(t: Temp) { t.fahrenheit += 1.0 }
                    fun reset(t: Temp) { t.fahrenheit = 0.0 }
                    fun read(t: Temp) = t.fahrenheit + t.fahrenheit
                }
                """));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JHeater.java", """
                package p;
                public class JHeater {
                    public void warm(Temp t) { t.setFahrenheit(t.getFahrenheit() + 1.0); }
                }
                """));
        // the getter and the setter, as in Java
        assertValue(2, MethodMetrics.COUPLING_INTENSITY, "p.Heater.warm(Temp)", files);
        assertValue(2, MethodMetrics.COUPLING_INTENSITY, "p.JHeater.warm", files);
        // the setter; the getter, read twice
        assertValue(1, MethodMetrics.COUPLING_INTENSITY, "p.Heater.reset(Temp)", files);
        assertValue(1, MethodMetrics.COUPLING_INTENSITY, "p.Heater.read(Temp)", files);
    }

    public void testWhatAFunctionUsesIsFoundOncePerFileAndRun() {
        final List<PsiFile> files = kotlin("class A(val x: Int) { fun m() = x }");
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final KotlinComputations.FileUses uses = KotlinComputations.FileUses.of(files.get(0), context);
        for (final KtDeclaration method : KotlinComputations.FileRows.of(files.get(0), context).methods().keySet()) {
            assertSame(uses.ofMethod(method), KotlinComputations.FileUses.of(files.get(0), context).ofMethod(method));
        }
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

    // The foreign function that is called is not the parameter of its name, which is not accessed; one of function type
    // is, and calls nothing foreign
    public void testACallOfAFunctionNamedAsAParameter() {
        final List<PsiFile> files = kotlin("fun total() = 1",
                "class A { fun f(total: Int) { total() }\n fun g(total: () -> Int) { total() } }");
        assertValue(1, MethodMetrics.COUPLING_INTENSITY, "p.A.f(Int)", files);
        assertValue(0, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.A.f(Int)", files);
        assertValue(0, MethodMetrics.COUPLING_INTENSITY, "p.A.g(() -> Int)", files);
        assertValue(1, MethodMetrics.NUM_ACCESSED_VARIABLES, "p.A.g(() -> Int)", files);
    }
}
