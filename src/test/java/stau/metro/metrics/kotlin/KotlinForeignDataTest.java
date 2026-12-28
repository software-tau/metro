package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// `method.atfd`, `class.atfd` and `class.woc` of the Kotlin rows (Lanza and Marinescu), with values computed by hand
/// and, where it helps, the Java twin computed in the same test.
public class KotlinForeignDataTest extends MetricTestCase {

    private int files;

    // each Kotlin source goes in a file of package p, in a directory of its own for each call
    private Map<String, Double> values(Metric metric, String... kotlin) {
        final List<PsiFile> added = new ArrayList<>();
        files++;
        for (int i = 0; i < kotlin.length; i++) {
            added.add(myFixture.addFileToProject("d" + files + "/p/K" + i + ".kt", "package p\n" + kotlin[i] + "\n"));
        }
        return calculate(metric, added);
    }

    private void assertValue(double expected, String key, Map<String, Double> values) {
        assertEquals(values.toString(), expected, values.get(key), 1e-9);
    }

    // ---------------------------------------------------------------- method.atfd and class.atfd

    public void testThreePropertiesOfAnotherClassAreThree() {
        final String person = "class Person(val first: String, val last: String, var age: Int)";
        final String report = "class Report { fun line(p: Person) = p.first + p.last + p.age }";
        assertValue(3, "p.Report.line(Person)", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA, person, report));
        final Map<String, Double> classes = values(ClassMetrics.ACCESS_TO_FOREIGN_DATA, person, report);
        assertValue(3, "p.Report", classes);
        assertValue(0, "p.Person", classes);
    }

    public void testTheInitRowCountsOnlyTheInitializationOfItsClass() {
        final Map<String, Double> values = values(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "class Person(val first: String, val last: String, var age: Int)",
                "class R(p: Person) { val n = p.first; fun line(q: Person) = q.last + q.age }");
        assertValue(1, "p.R.<init>(Person)", values);
        assertValue(2, "p.R.line(Person)", values);
    }

    public void testTheInitRowLeavesOutFunctionsAccessorsNestedClassesAndTheCompanion() {
        final Map<String, Double> values = values(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "class Person(val first: String, val last: String, var age: Int, val nick: String)",
                """
                open class Base(name: String)
                class R(p: Person, private val other: Person) : Base(p.nick) {
                    val n = p.first
                    init { println(p.age) }
                    val upper: String get() = other.last
                    val task = object : Runnable { override fun run() { println(other.last) } }
                    fun line(q: Person) = q.last + q.age
                    class Nested { fun m(q: Person) = q.nick + q.first }
                    companion object { fun make(q: Person) = q.last }
                }
                """);
        // nick (the supertype call of the header), first (an initializer) and age (an init block)
        assertValue(3, "p.R.<init>(Person, Person)", values);
        assertValue(1, "p.R.upper.get()", values);
        assertValue(2, "p.R.line(Person)", values);
        assertValue(2, "p.R.Nested.m(Person)", values);
        assertValue(1, "p.R.Companion.make(Person)", values);
    }

    public void testReadingAndWritingOneAttributeIsOne() {
        assertValue(1, "p.R.m(C)", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "class C { var n = 0 }\nclass R { fun m(c: C) { c.n = c.n + 1; c.n++ } }"));
    }

    public void testComputedAbstractAndConstPropertiesAreNotData() {
        assertValue(1, "p.R.m(C, I)", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                """
                interface I { val name: String }
                object K { const val LIMIT = 3 }
                class C(val first: String) { val upper: String get() = first.uppercase() }
                class R { fun m(c: C, i: I) = c.upper + i.name + K.LIMIT + c.first }
                """));
    }

    public void testOwnInheritedAndCompanionDataIsNotForeign() {
        assertValue(0, "p.Sub", values(ClassMetrics.ACCESS_TO_FOREIGN_DATA,
                """
                open class Base { var a = 0 }
                class Sub(val b: Int) : Base() {
                    fun m(other: Sub) = a + b + other.a + other.b + count
                    companion object { var count = 0; fun make(s: Sub) = s.b }
                }
                """));
    }

    public void testTheNamesOfNamedArgumentsAreNotAccesses() {
        assertValue(0, "p.R.m()", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "class Point(val x: Int, val y: Int)\nclass R { fun m() = Point(x = 1, y = 2) }"));
    }

    public void testTheStandardLibraryIsLeftOut() {
        assertValue(0, "p.R.m(List<Int>)", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "class R { fun m(l: List<Int>) = l.size + \"abc\".length + Pair(1, 2).first }"));
    }

    public void testANestedClassIsForeignAndHasItsOwnRow() {
        final Map<String, Double> values = values(ClassMetrics.ACCESS_TO_FOREIGN_DATA,
                "class Outer { var n = 0; inner class Inner { val k = 1; fun m() = n }; fun k(i: Inner) = i.k }");
        assertValue(1, "p.Outer", values);
        assertValue(1, "p.Outer.Inner", values);
    }

    public void testAPropertyReferenceAndAnObjectExpressionCount() {
        assertValue(2, "p.R", values(ClassMetrics.ACCESS_TO_FOREIGN_DATA,
                """
                class Point(val x: Int, val y: Int)
                class R {
                    val getX = Point::x
                    val task = object : Runnable { override fun run() { println(Point(1, 2).y) } }
                }
                """));
    }

    public void testATopLevelPropertyOfAnotherFileIsForeign() {
        assertValue(1, "p.K1Kt.m()", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "var counter = 0", "fun m() = counter + 1"));
    }

    public void testTheFieldsAndGettersOfJavaAreItsAttributes() {
        myFixture.addClass("""
                package j;
                public class Person {
                    public String nick;
                    private String first;
                    private int age;
                    public String getFirst() { return first; }
                    public int getAge() { return age; }
                    public void setAge(int age) { this.age = age; }
                    public String getFull() { return first + nick; }
                }
                """);
        assertValue(3, "p.R.m(Person)", values(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                """
                import j.Person
                class R { fun m(p: Person): String { p.age = p.getAge() + 1; return p.first + p.nick + p.full } }
                """));
    }

    public void testJavaCodeReadsTheAttributesOfAKotlinClass() {
        final PsiFile kotlin = myFixture.addFileToProject("k/p/Person.kt",
                "package p\nclass Person(val first: String, var age: Int) { val upper get() = first.uppercase() }");
        final PsiFile java = myFixture.addFileToProject("k/p/R.java", """
                package p;
                class R {
                    int m(Person p) {
                        p.setAge(p.getAge() + 1);
                        return p.getFirst().length() + p.getUpper().length();
                    }
                }
                """);
        assertValue(2, "p.R.m", calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA, List.of(kotlin, java)));
    }

    // ---------------------------------------------------------------- class.woc

    public void testTwoPropertiesAndOneFunctionWeighAThirdAsInJava() {
        assertValue(1.0 / 3, "p.C", values(ClassMetrics.WEIGHT_OF_CLASS,
                "class C(val a: Int, val b: Int) { fun sum() = a + b; private fun helper() {} }"));
        myFixture.addClass("""
                package j;
                public class C {
                    private final int a;
                    private final int b;
                    public C(int a, int b) { this.a = a; this.b = b; }
                    public int getA() { return a; }
                    public int getB() { return b; }
                    public int sum() { return a + b; }
                }
                """);
        assertValue(1.0 / 3, "j.C", calculate(ClassMetrics.WEIGHT_OF_CLASS,
                List.of(myFixture.findClass("j.C").getContainingFile())));
    }

    public void testAVarIsAGetterAndASetter() {
        // public: getter and setter of a, getter of b (its setter is private), f; functional: f
        assertValue(1.0 / 4, "p.C", values(ClassMetrics.WEIGHT_OF_CLASS,
                "class C(var a: Int) { var b = 0\n private set\n fun f() { b = a } }"));
    }

    public void testAFieldThatAnyCodeSeesIsOneMemberWhateverTheNameOfItsAnnotation() {
        // public: the field of a, f; functional: f
        assertValue(1.0 / 2, "p.C", values(ClassMetrics.WEIGHT_OF_CLASS,
                "import kotlin.jvm.JvmField as Exposed\nclass C(@Exposed var a: Int) { fun f() {} }"));
    }

    public void testAComputedPropertyIsFunctional() {
        // public: getter of a, getter of double; functional: double
        assertValue(1.0 / 2, "p.C", values(ClassMetrics.WEIGHT_OF_CLASS,
                "class C(val a: Int) { val double: Int get() = a * 2 }"));
    }

    public void testHiddenAndGeneratedMembersAreNotCounted() {
        // public: getter of x, f; copy, componentN, equals... are generated; internal and private are not public
        assertValue(1.0 / 2, "p.D", values(ClassMetrics.WEIGHT_OF_CLASS,
                "data class D(val x: Int, internal val y: Int) { fun f() = x; internal fun g() = y; "
                        + "private val z = 1 }"));
    }

    // unlike the metrics of mutable state, which count them on the class that declares it
    public void testTheMembersOfACompanionObjectCountOnItsRow() {
        final Map<String, Double> values = values(ClassMetrics.WEIGHT_OF_CLASS,
                "class C(val a: Int) { fun f() = a; companion object { const val K = 1; val s = 1; fun make() = 1; "
                        + "fun other() = 2 } }");
        assertValue(1.0 / 2, "p.C", values);
        assertValue(2.0 / 4, "p.C.Companion", values);
    }

    public void testAConstIsOneField() {
        assertValue(1.0 / 2, "p.O", values(ClassMetrics.WEIGHT_OF_CLASS,
                "object O { const val K = 1; fun f() = K }"));
    }
}
