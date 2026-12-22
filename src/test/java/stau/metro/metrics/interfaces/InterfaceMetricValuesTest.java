package stau.metro.metrics.interfaces;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import stau.metro.testutil.MetricTestCase;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class InterfaceMetricValuesTest extends MetricTestCase {

    public void testANestedInterfaceAndItsOuterInterfaceFormNoCycle() {
        final Map<String, Double> values = calculate(InterfaceMetrics.NUM_CYCLIC_DEPENDENCIES,
                "interface Outer { Inner make(); interface Inner { Outer back(); } }");
        assertEquals(0.0, values.get("Outer"));
        assertEquals(0.0, values.get("Outer.Inner"));
    }

    public void testTrueCommentRatioExcludesCommentsOfNestedInterface() {
        final Map<String, Double> values = calculate(InterfaceMetrics.TRUE_COMMENT_RATIO,
                """
                interface Outer {
                    int A = 1;
                    interface Inner {
                        // one
                        // two
                        // three
                        int B = 2;
                    }
                }
                """);
        assertEquals(0.0, values.get("Outer"));
        assertEquals(1.0, values.get("Outer.Inner"));
    }

    public void testJavadocLinesExcludeJavadocOfNestedInterface() {
        final Map<String, Double> values = calculate(InterfaceMetrics.JAVADOC_LINES_OF_CODE,
                """
                interface Outer {
                    int A = 1;
                    interface Inner {
                        /**
                         * Documented.
                         */
                        int B = 2;
                    }
                }
                """);
        assertEquals(0.0, values.get("Outer"));
        assertEquals(3.0, values.get("Outer.Inner"));
    }

    public void testSourceLinesCountAnonymousClassOnce() {
        final Map<String, Double> values = calculate(InterfaceMetrics.SOURCE_LINES_OF_CODE,
                """
                interface I {
                    // comment
                    default Runnable task() {
                        return new Runnable() {
                            public void run() {
                            }
                        };
                    }
                }
                """);
        assertEquals(8.0, values.get("I"));
    }

    public void testSizeOperationsExcludeObjectMethods() {
        final Map<String, Double> values = calculate(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS,
                "interface I { void a(); }",
                "interface J extends I { void b(); }");
        assertEquals(1.0, values.get("I"));
        assertEquals(2.0, values.get("J"));
    }

    public void testSizeOperationsCountEachMethodOnceAndSkipInheritedStaticAndPrivate() {
        final Map<String, Double> values = calculate(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS,
                "interface I { void i(); default void d() {} static void si() {} private void pi() {} }",
                "interface J extends I { void i(); void j(); }");
        assertEquals(4.0, values.get("I"));
        assertEquals(3.0, values.get("J"));
    }

    public void testSizeOperationsAttributesExcludeObjectMethods() {
        final Map<String, Double> values = calculate(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES,
                "interface I { int X = 1; void a(); }");
        assertEquals(2.0, values.get("I"));
    }

    public void testJavadocBoundToNestedInterfaceAfterCodeOnTheSameLineIsNotSubtractedFromTheOuter() {
        final String source = "interface A {\n    int x = 1; /** d */\n    interface I {\n    }\n}\n";
        final List<PsiFile> files = List.of(myFixture.addClass(source).getContainingFile());
        final double loc = calculate(InterfaceMetrics.LINES_OF_CODE, files).get("A");
        final Map<String, Double> sloc = calculate(InterfaceMetrics.SOURCE_LINES_OF_CODE, files);
        // the second line holds code of A, so it is one of its lines though the nested class starts on it
        assertEquals(3.0, loc);
        assertEquals(3.0, sloc.get("A"));
        assertTrue(sloc.get("A") <= loc);
        assertEquals(0.0, calculate(InterfaceMetrics.TRUE_COMMENT_RATIO, files).get("A"));
    }

    public void testNumImplementationsCountsAnAbstractClassAndItsSubclasses() {
        final Map<String, Double> values = calculate(InterfaceMetrics.NUM_IMPLEMENTATIONS,
                "interface I {}",
                "abstract class Base implements I {}",
                "class Impl extends Base {}");
        // every class that is not an interface counts, abstract or not (the help says so): Base and Impl
        assertEquals(2.0, values.get("I"));
    }

    public void testNumImplementationsCountsConcreteInheritorsOnly() {
        final Map<String, Double> values = calculate(InterfaceMetrics.NUM_IMPLEMENTATIONS,
                "interface I {}",
                "interface J extends I {}",
                "class A implements I {}",
                "class B extends A {}",
                "class C implements J {}");
        // I: A, B (through A) and C (through J); the subinterface J is not an implementation
        assertEquals(3.0, values.get("I"));
        assertEquals(1.0, values.get("J")); // C
    }

    public void testSubinterfacesAndImplementationsOnlyCountNamedClassesOfTheScope() {
        myFixture.addClass("interface K extends I {}"); // outside the scope
        myFixture.addClass("class X implements I {}");  // outside the scope
        final List<PsiFile> files = addClasses(
                "interface I {}",
                "interface J extends I {}",
                "class A implements I { void f() { new I() {}; } }",
                "class B extends X {}");
        final AnalysisScope scope = scopeOf(files);
        final Map<String, Double> subinterfaces = calculate(InterfaceMetrics.NUM_SUBINTERFACES, scope, files);
        final Map<String, Double> implementations = calculate(InterfaceMetrics.NUM_IMPLEMENTATIONS, scope, files);

        // I: subinterface J (K is outside); implementations A and B through X (X is outside, the anonymous class is
        // left out)
        assertEquals(Map.of("I", 1.0, "J", 0.0), subinterfaces);
        assertEquals(Map.of("I", 2.0, "J", 0.0), implementations);
    }

    public void testAnnotationTypesAndLocalInterfacesHaveNoRow() {
        final Map<String, Double> values = calculate(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS,
                "@interface Ann {}",
                "interface I { void a(); }",
                "class C { void m() { interface Local { void x(); } } }");
        assertEquals(Map.of("I", 1.0), values);
    }

    public void testLineAndCommentMetricsOfAnInterfaceWithANestedInterface() {
        final List<PsiFile> files = addClasses("""
                interface Outer {
                    // line comment
                    /* block
                       comment */
                    /** doc */
                    int A = 1;

                    interface Inner {
                        // inner line
                        /** inner
                          * doc */
                        int B = 2;
                    }

                    /** outer doc */
                    int C = 3; // trailing
                }
                """);
        final Map<String, Map<String, Double>> actual = new LinkedHashMap<>();
        actual.put("LINES_OF_CODE", calculate(InterfaceMetrics.LINES_OF_CODE, files));
        actual.put("SOURCE_LINES_OF_CODE", calculate(InterfaceMetrics.SOURCE_LINES_OF_CODE, files));
        actual.put("COMMENT_LINES_OF_CODE", calculate(InterfaceMetrics.COMMENT_LINES_OF_CODE, files));
        actual.put("JAVADOC_LINES_OF_CODE", calculate(InterfaceMetrics.JAVADOC_LINES_OF_CODE, files));
        actual.put("COMMENT_RATIO", calculate(InterfaceMetrics.COMMENT_RATIO, files));
        actual.put("TRUE_COMMENT_RATIO", calculate(InterfaceMetrics.TRUE_COMMENT_RATIO, files));
        assertEquals(Map.of(
                "LINES_OF_CODE", Map.of("Outer", 9.0, "Outer.Inner", 6.0),
                "SOURCE_LINES_OF_CODE", Map.of("Outer", 4.0, "Outer.Inner", 3.0),
                "COMMENT_LINES_OF_CODE", Map.of("Outer", 6.0, "Outer.Inner", 3.0),
                "JAVADOC_LINES_OF_CODE", Map.of("Outer", 2.0, "Outer.Inner", 2.0),
                "COMMENT_RATIO", Map.of("Outer", 2.0 / 3.0, "Outer.Inner", 0.5),
                "TRUE_COMMENT_RATIO", Map.of("Outer", 1.25, "Outer.Inner", 1.0)), actual);
    }

    // Half-written code: a method without a return type is neither a command nor a query, as in a class
    public void testAMethodWithoutAReturnTypeIsNotAQuery() {
        final Map<String, Double> values = calculate(InterfaceMetrics.NUM_QUERIES,
                "interface I { int size(); void clear(); foo(); }");
        assertEquals(1.0, values.get("I"));
    }
}
