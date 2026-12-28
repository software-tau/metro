package stau.metro.metrics.classes;

import com.intellij.psi.PsiFile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.GeneratedMembers;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `method.atfd`, `class.atfd` and `class.woc` of Java classes (Lanza and Marinescu), with values computed by hand.
public class ForeignDataAndWeightTest extends MetricTestCase {

    private static final String PERSON = """
            class Person {
                private String first;
                private String last;
                private int age;
                String nick;
                String getFirst() { return first; }
                String getLast() { return this.last; }
                int getAge() { return age; }
                void setAge(int age) { this.age = age; }
                String getFull() { return first + " " + last; }
                boolean isAdult() { return age >= 18; }
            }
            """;

    // ---------------------------------------------------------------- method.atfd and class.atfd

    public void testThreePropertiesReadThroughGettersAreThree() {
        final List<PsiFile> files = addClasses(PERSON,
                "class Report { String line(Person p) { return p.getFirst() + p.getLast() + p.getAge(); } }");
        final Map<String, Double> methods = calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA, files);
        assertEquals(methods.toString(), 3.0, methods.get("Report.line"));
        assertEquals(methods.toString(), 0.0, methods.get("Person.getFirst"));
        final Map<String, Double> classes = calculate(ClassMetrics.ACCESS_TO_FOREIGN_DATA, files);
        assertEquals(classes.toString(), 3.0, classes.get("Report"));
        assertEquals(classes.toString(), 0.0, classes.get("Person"));
    }

    public void testAFieldAndItsAccessorsAreOneAttribute() {
        final Map<String, Double> values = calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA, PERSON,
                "class R { void m(Person p) { p.setAge(p.getAge() + 1); String n = p.nick; p.nick = n; } }");
        assertEquals(values.toString(), 2.0, values.get("R.m"));
    }

    public void testAGetterWithLogicIsNotAnAccessToData() {
        final Map<String, Double> values = calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA, PERSON,
                "class R { boolean m(Person p) { return p.getFull().isEmpty() && p.isAdult(); } }");
        assertEquals(values.toString(), 0.0, values.get("R.m"));
    }

    public void testTheClassCountsEachAttributeOnceForAllItsMethods() {
        final Map<String, Double> values = calculate(ClassMetrics.ACCESS_TO_FOREIGN_DATA, PERSON,
                """
                class R {
                    String a(Person p) { return p.getFirst(); }
                    String b(Person p) { return p.getFirst() + p.nick; }
                }
                """);
        assertEquals(values.toString(), 2.0, values.get("R"));
    }

    public void testOwnAndInheritedDataIsNotForeign() {
        final Map<String, Double> values = calculate(ClassMetrics.ACCESS_TO_FOREIGN_DATA,
                "class Base { protected int a; int getA() { return a; } }",
                "class Sub extends Base { int b; int m(Sub other) { return a + getA() + b + other.b + other.a; } }");
        assertEquals(values.toString(), 0.0, values.get("Sub"));
    }

    public void testConstantsAndTheStandardLibraryAreLeftOut() {
        final Map<String, Double> values = calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "class Config { static final int LIMIT = 3; static int count; }",
                "enum Color { RED }",
                """
                class R {
                    Object m() {
                        Color c = Color.RED;
                        Object order = String.CASE_INSENSITIVE_ORDER;
                        return Config.LIMIT + Config.count;
                    }
                }
                """);
        assertEquals(values.toString(), 1.0, values.get("R.m"));
    }

    public void testTheLengthOfAnArrayIsNotForeignData() {
        final Map<String, Double> values = calculate(ClassMetrics.ACCESS_TO_FOREIGN_DATA, PERSON,
                """
                class R {
                    int size(Person[] people) { return people.length; }
                    String first(Person[] people) { return people.length == 0 ? "" : people[0].nick; }
                    Runnable task(int[] a) { return new Runnable() { public void run() { print(a.length); } }; }
                    void print(int size) { }
                }
                """,
                "record Cells(int[] cells) { int size() { return cells.length; } }",
                "enum Kind { ONE; int size(int[] a) { return a.length; } }");
        // Person.nick
        assertEquals(values.toString(), 1.0, values.get("R"));
        assertEquals(values.toString(), 0.0, values.get("Cells"));
        assertEquals(values.toString(), 0.0, values.get("Kind"));
    }

    public void testANestedClassIsForeignAndHasItsOwnRow() {
        final Map<String, Double> values = calculate(ClassMetrics.ACCESS_TO_FOREIGN_DATA,
                "class Outer { int n; class Inner { int k; int m() { return n; } } int k(Inner i) { return i.k; } }");
        assertEquals(values.toString(), 1.0, values.get("Outer"));
        assertEquals(values.toString(), 1.0, values.get("Outer.Inner"));
    }

    public void testTheCodeOfLambdasAndAnonymousClassesCounts() {
        final String code = """
                class R {
                    Runnable m(Person p) {
                        java.util.function.Supplier<String> s = () -> p.getFirst();
                        return new Runnable() { public void run() { p.setAge(1); } };
                    }
                }
                """;
        final Map<String, Double> methods = calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA, PERSON, code);
        assertEquals(methods.toString(), 2.0, methods.get("R.m"));
    }

    public void testTheDataOfAnAnonymousClassAndOfItsEnclosingClassIsNotForeign() {
        final Map<String, Double> values = calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA, PERSON, """
                class R {
                    static int counter;
                    Runnable task(Person p) {
                        return new Runnable() { int ticks; public void run() { counter++; ticks++; p.nick = ""; } };
                    }
                }
                """);
        assertEquals(values.toString(), 1.0, values.get("R.task"));
    }

    public void testTheAccessorsOfARecordAreItsFields() {
        final Map<String, Double> values = calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "record Point(int x, int y) { int sum() { return x + y; } }",
                "class R { int m(Point p) { return p.x() + p.y() + p.sum(); } }");
        assertEquals(values.toString(), 2.0, values.get("R.m"));
    }

    public void testAnAbstractMethodHasNoValue() {
        final Map<String, Double> values = calculate(MethodMetrics.ACCESS_TO_FOREIGN_DATA,
                "abstract class A { abstract int m(); }");
        assertFalse(values.toString(), values.containsKey("A.m"));
    }

    // ---------------------------------------------------------------- class.woc

    public void testTwoGettersAndOneMethodWeighAThird() {
        final Map<String, Double> values = calculate(ClassMetrics.WEIGHT_OF_CLASS, """
                public class C {
                    private int a;
                    private int b;
                    public C(int a, int b) { this.a = a; this.b = b; }
                    public int getA() { return a; }
                    public int getB() { return b; }
                    public int sum() { return a + b; }
                    private void helper() {}
                }
                """);
        assertEquals(values.toString(), 1.0 / 3, values.get("C"), 1e-9);
    }

    public void testPublicFieldsAndSettersAreDataAndLogicIsNot() {
        // public members: f, setA, getFull, isEmpty and run; functional: getFull, isEmpty and run
        final Map<String, Double> values = calculate(ClassMetrics.WEIGHT_OF_CLASS, """
                public abstract class C {
                    public int f;
                    private String a;
                    public void setA(String a) { this.a = a; }
                    public String getFull() { return a + f; }
                    public boolean isEmpty() { return a.isEmpty(); }
                    public abstract void run();
                    int packagePrivate() { return 0; }
                }
                """);
        assertEquals(values.toString(), 3.0 / 5, values.get("C"), 1e-9);
    }

    public void testTheImplicitAccessorsOfARecordAreData() {
        final Map<String, Double> values = calculate(ClassMetrics.WEIGHT_OF_CLASS,
                "public record P(int x, int y) { public int sum() { return x + y; } }");
        assertEquals(values.toString(), 1.0 / 3, values.get("P"), 1e-9);
    }

    public void testTheAccessorsThatNobodyWroteAreDataAndTheOtherMethodsThatNobodyWroteDoNotCount() {
        for (final String name : List.of("Value", "Data")) {
            GeneratedMembers.addMethods(getTestRootDisposable(), name, "public int getA() { return this.a; }",
                    "public int getB() { return this.b; }", "public String toString() { return \"\" + this.a; }");
        }
        final Map<String, Double> values = calculate(ClassMetrics.WEIGHT_OF_CLASS,
                "public class Value { private int a; private int b; public int sum() { return a + b; } }",
                "public class Data { private int a; private int b; }");
        assertEquals(values.toString(), 1.0 / 3, values.get("Value"), 1e-9);
        assertEquals(values.toString(), 0.0, values.get("Data"));
    }

    public void testEnumConstantsAreNotMembers() {
        final Map<String, Double> values = calculate(ClassMetrics.WEIGHT_OF_CLASS,
                "public enum E { A, B, C; public boolean first() { return this == A; } }");
        assertEquals(values.toString(), 1.0, values.get("E"));
    }

    public void testAClassWithoutPublicMembersIsZeroOverZero() {
        final Map<String, Double> values = calculate(ClassMetrics.WEIGHT_OF_CLASS,
                "class C { private int a; void m() {} }",
                "interface I { void m(); }");
        assertTrue(values.toString(), values.get("C").isNaN());
        assertFalse(values.toString(), values.containsKey("I"));
    }
}
