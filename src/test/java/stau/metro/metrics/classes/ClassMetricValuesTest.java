package stau.metro.metrics.classes;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.augment.PsiAugmentProvider;
import com.intellij.psi.impl.light.LightMethodBuilder;
import com.intellij.psi.impl.light.LightRecordField;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.testutil.GeneratedMembers;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.ModernFixture;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ClassMetricValuesTest extends MetricTestCase {

    public void testLocalAndAnonymousClassesHaveNoRow() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_ATTRIBUTES_ADDED,
                "class A { void m() { class L { int f; } new Object() { int g; }; } }");
        assertEquals(Map.of("A", 0.0), values);
    }

    public void testLackOfCohesionIgnoresFieldsOfOtherClasses() {
        final Map<String, Double> values = calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS,
                """
                class Config {
                    static int LIMIT;
                }
                """,
                """
                class A {
                    int one() { return Config.LIMIT; }
                    int two() { return Config.LIMIT + 1; }
                }
                """);
        assertEquals(2.0, values.get("A"));
    }

    public void testDepthOfInheritanceSurvivesCyclicHierarchy() {
        final Map<String, Double> values = calculate(ClassMetrics.DEPTH_OF_INHERITANCE,
                "class A extends B {}",
                "class B extends A {}");
        assertEquals(1.0, values.get("A"));
        assertEquals(1.0, values.get("B"));
    }

    public void testDepthOfInheritanceSkipsRecordsLikeEnums() {
        final Map<String, Double> values = calculate(ClassMetrics.DEPTH_OF_INHERITANCE,
                "record R(int x) {}",
                "enum E { A }",
                "class C {}");
        assertEquals(Map.of("C", 1.0), values);
    }

    // A superclass that does not resolve, such as one of a library missing from the module, is taken as Object, which
    // is what the platform's getSuperClass() gives: A has the depth of a class that extends nothing, though its real
    // depth is at least 2, and B counts from it. A is a root class. Without a JDK see ClassHierarchyWithoutJdkTest
    public void testDepthOfInheritanceTakesAnUnresolvedSuperclassAsObject() {
        final List<PsiFile> files = addClasses(
                "package p; class A extends Unresolved {}",
                "package p; class B extends A {}");
        final Map<String, Double> depth = calculate(ClassMetrics.DEPTH_OF_INHERITANCE, files);
        assertEquals(1.0, depth.get("p.A"));
        assertEquals(2.0, depth.get("p.B"));
        assertEquals(1.0, calculate(ProjectMetrics.NUM_ROOT_CLASSES, files).get("project"));
    }

    public void testANestedClassAndItsOuterClassFormNoCycle() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_CYCLIC_DEPENDENCIES,
                "class Outer { int n; Inner make() { return new Inner(); } class Inner { int x() { return n; } } }");
        assertEquals(0.0, values.get("Outer"));
        assertEquals(0.0, values.get("Outer.Inner"));
    }

    public void testACycleThroughANestedClassIsACycleOfItsOuterClass() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_CYCLIC_DEPENDENCIES,
                "class A { void m(Outer.Inner i) {} }",
                "class Outer { static class Inner { A a; } }");
        assertEquals(1.0, values.get("A"));
        assertEquals(1.0, values.get("Outer"));
        assertEquals(1.0, values.get("Outer.Inner"));
    }

    public void testANestedClassHasTheLevelOrderOfItsOuterClass() {
        final Map<String, Double> values = calculate(ClassMetrics.LEVEL_ORDER,
                "class B {}",
                "class Outer { static class Inner { B b; } }");
        assertEquals(2.0, values.get("Outer"));
        assertEquals(2.0, values.get("Outer.Inner"));
        assertEquals(1.0, values.get("B"));
    }

    public void testMessagePassingCouplingKeepsCallsOfOuterClassAroundNestedClass() {
        final Map<String, Double> values = calculate(ClassMetrics.MESSAGE_PASSING_COUPLING,
                """
                class Outer {
                    void before() { a(); b(); }
                    static class Inner {
                        void inner() { c(); }
                        void c() {}
                    }
                    void after() { d(); }
                    void a() {}
                    void b() {}
                    void d() {}
                }
                """);
        assertEquals(3.0, values.get("Outer"));
        assertEquals(1.0, values.get("Outer.Inner"));
    }

    public void testMessagePassingCouplingCountsCallsOfAnonymousClassesForEnclosingClass() {
        final Map<String, Double> values = calculate(ClassMetrics.MESSAGE_PASSING_COUPLING,
                """
                class Outer {
                    Runnable task() {
                        return new Runnable() {
                            public void run() { a(); }
                        };
                    }
                    void a() {}
                }
                """);
        assertEquals(1.0, values.get("Outer"));
    }

    public void testMessagePassingCouplingMeasuresNestedEnumsAndAbstractClasses() {
        final Map<String, Double> values = calculate(ClassMetrics.MESSAGE_PASSING_COUPLING,
                """
                class Outer {
                    void a() { x(); }
                    void x() {}
                    enum Kind {
                        A;
                        void k() { y(); z(); }
                        void y() {}
                        void z() {}
                    }
                }
                """,
                """
                abstract class Base {
                    void m() { a(); b(); }
                    void a() {}
                    void b() {}
                }
                """);
        assertEquals(1.0, values.get("Outer"));
        assertEquals(2.0, values.get("Outer.Kind"));
        assertEquals(2.0, values.get("Base"));
    }

    public void testAverageOperationSizeDoesNotCountMethodsOfAnonymousClasses() {
        final Map<String, Double> values = calculate(ClassMetrics.AVERAGE_OPERATION_SIZE,
                """
                class A {
                    void m() {
                        Runnable r = new Runnable() { public void run() { System.out.println(); } };
                        r.run();
                    }
                }
                """);
        assertEquals(3.0, values.get("A"));
    }

    public void testJUnit5TestMethodsAreCounted() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_TEST_METHODS,
                """
                package org.junit.jupiter.api;
                public @interface Test {}
                """,
                """
                class MyTest {
                    @org.junit.jupiter.api.Test
                    void works() {}
                }
                """);
        assertEquals(1.0, values.get("MyTest"));
    }

    public void testParameterizedTestIsCounted() {
        assertJUnit5AnnotationCounts("params.ParameterizedTest", ClassMetrics.NUM_TEST_METHODS);
    }

    public void testParameterizedTestAssertionsAreCounted() {
        assertJUnit5AnnotationCounts("params.ParameterizedTest", ClassMetrics.NUM_TEST_ASSERTS);
    }

    public void testRepeatedTestIsCounted() {
        assertJUnit5AnnotationCounts("api.RepeatedTest", ClassMetrics.NUM_TEST_METHODS);
    }

    public void testTestFactoryIsCounted() {
        assertJUnit5AnnotationCounts("api.TestFactory", ClassMetrics.NUM_TEST_METHODS);
    }

    public void testTestTemplateIsCounted() {
        assertJUnit5AnnotationCounts("api.TestTemplate", ClassMetrics.NUM_TEST_METHODS);
    }

    private void assertJUnit5AnnotationCounts(String annotation, stau.metro.core.Metric metric) {
        final int dot = annotation.indexOf('.');
        final Map<String, Double> values = calculate(metric,
                "package org.junit.jupiter." + annotation.substring(0, dot) + ";\npublic @interface "
                        + annotation.substring(dot + 1) + " {}\n",
                """
                class MyTest {
                    @org.junit.jupiter.%s
                    void works(int i) { assertEquals(i, i); }
                }
                """.formatted(annotation));
        assertEquals(1.0, values.get("MyTest"));
    }

    public void testAnnotationMetaAnnotatedWithTestableIsCounted() {
        final String[] stubs = {
                "package org.junit.platform.commons.annotation;\npublic @interface Testable {}\n",
                "package my;\n@org.junit.platform.commons.annotation.Testable\npublic @interface Direct {}\n",
                "package my;\n@Direct\npublic @interface Indirect {}\n",
        };
        final String source = """
                class MyTest {
                    @my.Direct void a() {}
                    @my.Indirect void b() {}
                    void c() {}
                }
                """;
        final Map<String, Double> values = calculate(ClassMetrics.NUM_TEST_METHODS, stubs[0], stubs[1], stubs[2], source);
        assertEquals(2.0, values.get("MyTest"));
    }

    public void testCommentsOfANamedNestedClassCountOnlyForIt() {
        final Map<String, Double> values = calculate(ClassMetrics.COMMENT_LINES_OF_CODE,
                """
                class A {
                    // one
                    Object field = new Object() {
                        // two
                    };
                    class Inner {
                        int y;
                        // three
                    }
                }
                """);
        assertEquals(2.0, values.get("A"));
        assertEquals(1.0, values.get("A.Inner"));
    }

    public void testTrueCommentRatioExcludesCommentsOfNestedClass() {
        final Map<String, Double> values = calculate(ClassMetrics.TRUE_COMMENT_RATIO,
                """
                class Outer {
                    int a;
                    static class Inner {
                        // one
                        // two
                        // three
                        int b;
                    }
                }
                """);
        assertEquals(0.0, values.get("Outer"));
        assertEquals(1.0, values.get("Outer.Inner"));
    }

    public void testMaximumOperationComplexityKeepsMaximumAroundNestedClass() {
        final Map<String, Double> values = calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY,
                """
                class Outer {
                    void big(boolean a, boolean b) {
                        if (a) {}
                        if (b) {}
                    }
                    void small() {}
                    static class Inner {
                        void m() {}
                    }
                }
                """);
        assertEquals(3.0, values.get("Outer"));
        assertEquals(1.0, values.get("Outer.Inner"));
    }

    public void testMaximumOperationComplexityCountsAnonymousClassInEnclosingMethod() {
        final Map<String, Double> values = calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY,
                """
                class A {
                    void m(boolean x, boolean y) {
                        if (x) {}
                        Runnable r = new Runnable() {
                            public void run() {}
                        };
                        if (y) {}
                    }
                }
                """);
        assertEquals(3.0, values.get("A"));
    }

    public void testMaximumOperationSizeKeepsMaximumAroundNestedClass() {
        final Map<String, Double> values = calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE,
                """
                class Outer {
                    void big() { a(); a(); a(); }
                    void small() {}
                    static class Inner {
                        void m() {}
                    }
                    void a() {}
                }
                """);
        assertEquals(3.0, values.get("Outer"));
        assertEquals(0.0, values.get("Outer.Inner"));
    }

    public void testMaximumOperationSizeCountsAnonymousClassInEnclosingMethod() {
        final Map<String, Double> values = calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE,
                """
                class A {
                    void m() {
                        a();
                        Runnable r = new Runnable() {
                            public void run() { a(); }
                        };
                        a();
                    }
                    void a() {}
                }
                """);
        assertEquals(4.0, values.get("A"));
    }

    public void testNumSubclassesIsNotStaleAcrossRuns() {
        final List<PsiFile> files = List.of(myFixture.addClass("class Base {}").getContainingFile());
        assertEquals(0.0, calculate(ClassMetrics.NUM_SUBCLASSES, files).get("Base"));
        myFixture.addClass("class Sub extends Base {}");
        assertEquals(1.0, calculate(ClassMetrics.NUM_SUBCLASSES, files).get("Base"));
    }

    public void testChildrenAndSubclassesOnlyCountNamedClassesOfTheScope() {
        myFixture.addClass("class D extends A {}"); // outside the scope
        final List<PsiFile> files = addClasses(
                "class A {}",
                "class B extends A {}",
                "class C extends B { void f() { new A() {}; class L extends A {} } }",
                "class F extends D {}");
        final AnalysisScope scope = scopeOf(files);
        final Map<String, Double> children = calculate(ClassMetrics.NUM_CHILDREN, scope, files);
        final Map<String, Double> subclasses = calculate(ClassMetrics.NUM_SUBCLASSES, scope, files);

        // A: direct B (D is outside, the anonymous class and L are left out); at any depth B, C and F (through D)
        assertEquals(Map.of("A", 1.0, "B", 1.0, "C", 0.0, "F", 0.0), children);
        assertEquals(Map.of("A", 3.0, "B", 1.0, "C", 0.0, "F", 0.0), subclasses);
    }

    // Guard test: it passes without the fix too. Java files under resource roots are not stub-indexed in the fixture,
    // so R is never found as an inheritor; this only checks that it is not counted.
    public void testChildrenAndSubclassesIgnoreClassesUnderResourceRoots() {
        underResourceRoot("tpl/R.java", "package tpl; public class R extends p.A {}", res -> {
            final List<PsiFile> files = addClasses(
                    "package p; public class A {}",
                    "package p; public class B extends A {}");
            assertEquals(1.0, calculate(ClassMetrics.NUM_CHILDREN, files).get("p.A"));
            assertEquals(1.0, calculate(ClassMetrics.NUM_SUBCLASSES, files).get("p.A"));
        });
    }

    // The hierarchy is one for both languages: the Java subclass and the Kotlin one count
    public void testSubclassesCountKotlinClasses() {
        final List<PsiFile> files = addClasses("public class A {}", "public class B extends A {}");
        myFixture.addFileToProject("K.kt", "class K : A()");
        assertEquals(2.0, calculate(ClassMetrics.NUM_SUBCLASSES, files).get("A"));
        assertEquals(2.0, calculate(ClassMetrics.NUM_CHILDREN, files).get("A"));
    }

    public void testClassComplexityIgnoresSyntheticEnumAndRecordMethods() {
        final List<PsiFile> files = List.of(
                myFixture.addClass("enum E { A; void m(boolean b) { if (b) {} } }").getContainingFile(),
                myFixture.addClass("record R(int x, int y) { int sum(boolean b) { return b ? x : y; } }")
                        .getContainingFile());
        final Map<String, Double> wmc = calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, files);
        assertEquals(2.0, wmc.get("E"));
        assertEquals(2.0, wmc.get("R"));
        final Map<String, Double> average = calculate(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, files);
        assertEquals(2.0, average.get("E"));
        assertEquals(2.0, average.get("R"));
        final Map<String, Double> maximum = calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, files);
        assertEquals(2.0, maximum.get("R"));
    }

    public void testClassMetricsIgnoreSyntheticEnumAndRecordMembers() {
        final List<PsiFile> files = List.of(
                myFixture.addClass("enum E { A, B; /** doc */ int m() { return 1; } }").getContainingFile(),
                myFixture.addClass("record R(int x, int y) { /** doc */ int sum() { return x + y; } }")
                        .getContainingFile());
        final Map<String, Double> lcom = calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS, files);
        final Map<String, Double> noa = calculate(ClassMetrics.NUM_OPERATIONS_ADDED, files);
        final Map<String, Double> queries = calculate(ClassMetrics.NUM_QUERIES, files);
        final Map<String, Double> rfc = calculate(ClassMetrics.RESPONSE_FOR_CLASS, files);
        final Map<String, Double> parameters = calculate(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, files);
        final Map<String, Double> javadoc = calculate(ClassMetrics.PERCENT_METHODS_JAVADOCED, files);
        final Map<String, Double> constructors = calculate(ClassMetrics.NUM_CONSTRUCTORS, files);
        for (final String name : List.of("E", "R")) {
            assertEquals(name + " LCOM", 1.0, lcom.get(name));
            assertEquals(name + " NOA", 1.0, noa.get(name));
            assertEquals(name + " NumQueries", 1.0, queries.get(name));
            assertEquals(name + " RFC", 1.0, rfc.get(name));
            assertEquals(name + " OPavg", 0.0, parameters.get(name));
            assertEquals(name + " %Javadoc", 1.0, javadoc.get(name));
            assertEquals(name + " class.constructors", 0.0, constructors.get(name));
        }
    }

    public void testClassMetricsOfEnumWithoutOwnMethodsHaveNoValue() {
        final List<PsiFile> files = List.of(myFixture.addClass("enum F { A }").getContainingFile());
        final Double parameters = calculate(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, files).get("F");
        final Double javadoc = calculate(ClassMetrics.PERCENT_METHODS_JAVADOCED, files).get("F");
        assertTrue("OPavg " + parameters, parameters == null || parameters.isNaN());
        assertTrue("%Javadoc " + javadoc, javadoc == null || javadoc.isNaN());
    }

    public void testClassComplexityDoesNotCountDefaultGroupOfLabelSwitch() {
        final Map<String, Double> values = calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY,
                """
                class A {
                    int m(int x) {
                        switch (x) {
                            case 1:
                                return 1;
                            default:
                                return 0;
                        }
                    }
                }
                """);
        assertEquals(2.0, values.get("A"));
    }

    private static final String ARROW_SWITCHES = """
            class A {
                int m(int x) {
                    return switch (x) {
                        case 1 -> 10;
                        case 2 -> 20;
                        default -> 0;
                    };
                }
                void n(int x) {
                    switch (x) {
                        case 1 -> a();
                        case 2 -> a();
                    }
                }
                void a() {}
            }
            """;

    public void testWeightedMethodComplexityCountsArrowSwitchesAndSwitchExpressions() {
        final Map<String, Double> values = calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, ARROW_SWITCHES);
        assertEquals(7.0, values.get("A"));
    }

    public void testAverageOperationComplexityCountsArrowSwitchesAndSwitchExpressions() {
        final Map<String, Double> values = calculate(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, ARROW_SWITCHES);
        assertEquals(7.0 / 3.0, values.get("A"), 1.0e-9);
    }

    public void testMaximumOperationComplexityCountsArrowSwitchesAndSwitchExpressions() {
        final Map<String, Double> values = calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, ARROW_SWITCHES);
        assertEquals(3.0, values.get("A"));
    }

    public void testNumInterfacesImplementedSurvivesCyclicHierarchies() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_INTERFACES_IMPLEMENTED,
                "class A extends B implements I {}",
                "class B extends A {}",
                "interface I extends J {}",
                "interface J extends I {}");
        assertEquals(2.0, values.get("A"));
        assertEquals(2.0, values.get("B"));
    }

    public void testJavadocBoundToNestedClassAfterCodeOnTheSameLineIsNotSubtractedFromTheOuter() {
        final String source = "class A {\n    int x; /** d */\n    static class I {\n    }\n}\n";
        final List<PsiFile> files = List.of(myFixture.addClass(source).getContainingFile());
        final double loc = calculate(ClassMetrics.LINES_OF_CODE, files).get("A");
        final Map<String, Double> sloc = calculate(ClassMetrics.SOURCE_LINES_OF_CODE, files);
        // the second line holds code of A, so it is one of its lines though the nested class starts on it
        assertEquals(3.0, loc);
        assertEquals(3.0, sloc.get("A"));
        assertTrue(sloc.get("A") <= loc);
        assertEquals(0.0, calculate(ClassMetrics.TRUE_COMMENT_RATIO, files).get("A"));
    }

    private static final String[] SIZE_FIXTURE = {
            "class A { int f; public String toString() { return \"\"; } private void p() {} static void s() {} void m() {} }",
            "class B extends A { int g; void m() {} void n() {} }",
            "interface I { void i(); default void d() {} static void si() {} private void pi() {} }",
            "interface J extends I { void i(); void j(); }",
            "class C extends B implements J { public void i() {} public void j() {} }",
            "abstract class K { abstract void k(); }",
            "class L extends K { void k() {} }",
            "class M extends L {}"
    };

    public void testSizeOperationsCountEachMethodOnceWithoutObjectPrivateOrStatic() {
        final Map<String, Double> values = calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, SIZE_FIXTURE);
        assertEquals(4.0, values.get("A"));
        assertEquals(3.0, values.get("B"));
        assertEquals(6.0, values.get("C"));
        assertEquals(1.0, values.get("L"));
        assertEquals(1.0, values.get("M"));
    }

    public void testSizeOperationsAttributesCountEachMethodOnceWithoutObjectPrivateOrStatic() {
        final Map<String, Double> values = calculate(ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES, SIZE_FIXTURE);
        assertEquals(5.0, values.get("A"));
        assertEquals(5.0, values.get("B"));
    }

    public void testNumOperationsInheritedCountsOverriddenMethodsOnceWithoutObject() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, SIZE_FIXTURE);
        assertEquals(0.0, values.get("A"));
        assertEquals(1.0, values.get("B"));
        assertEquals(4.0, values.get("C"));
        assertEquals(0.0, values.get("L"));
        assertEquals(1.0, values.get("M"));
    }

    private List<String> memberMethodNames(String source, String className) {
        final PsiClass aClass = myFixture.addClass(source);
        assertEquals(className, aClass.getName());
        return ClassMembers.memberMethods(aClass).stream().map(PsiMethod::getName).sorted().toList();
    }

    public void testSizeOperationsCountAGenericMethodOverriddenWithAConcreteTypeOnce() {
        // A: m = 1. B: its own m(String) overrides A<String>.m(T), so 1 member and nothing inherited.
        final List<PsiFile> sources = addClasses(
                "class A<T> { void m(T t) {} }",
                "class B extends A<String> { void m(String s) {} }");
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("B"));
        assertEquals(0.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("B"));
    }

    public void testSizeOperationsCountACovariantOverrideOnce() {
        // Q: get() overrides P.get() with a narrower return type: 1 member, 0 inherited.
        final List<PsiFile> sources = addClasses(
                "class P { Object get() { return null; } }",
                "class Q extends P { String get() { return null; } }");
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("Q"));
        assertEquals(0.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("Q"));
    }

    public void testSizeOperationsCountAMethodInheritedThroughTwoInterfacesOnce() {
        // Z inherits Base.b() through X and through Y: 1 member, 1 inherited.
        final List<PsiFile> sources = addClasses(
                "interface Base { default void b() {} }",
                "interface X extends Base {}",
                "interface Y extends Base {}",
                "class Z implements X, Y {}");
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("Z"));
        assertEquals(1.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("Z"));
    }

    public void testSameMethodDeclaredInTwoSuperinterfacesCountsOnce() {
        // W inherits x() declared in both X2 and Y2: 1 member, 1 inherited (abstract methods do not count as NOI,
        // so the class is concrete through its own v()). Own v() + x() once = 2.
        final List<PsiFile> sources = addClasses(
                "interface X2 { void x(); }",
                "interface Y2 { void x(); }",
                "abstract class W implements X2, Y2 { void v() {} }");
        assertEquals(2.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("W"));
    }

    public void testAbstractSuperclassMethodWinsOverInterfaceDefault() {
        // CC inherits AB.f() (abstract, from the superclass) and D.f() (default): the class method wins (JLS 8.4.8),
        // it is abstract so NOI = 0, and the single member f counts once in CS(o) = 1.
        final List<PsiFile> sources = addClasses(
                "interface D { default void f() {} }",
                "abstract class AB { public abstract void f(); }",
                "abstract class CC extends AB implements D {}");
        assertEquals(0.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("CC"));
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("CC"));
    }

    public void testEnumSyntheticMethodsAreNotMembers() {
        // Own declared methods: e() only. values() and valueOf(String) are synthesized, and the methods of
        // java.lang.Enum (name, ordinal, compareTo, ...) are not counted, like those of Object.
        final List<PsiFile> sources = addClasses("enum E { X, Y; void e() {} }");
        assertEquals(List.of("e"), ClassMembers.memberMethods(((PsiJavaFile) sources.get(0)).getClasses()[0]).stream()
                .map(PsiMethod::getName).toList());
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("E"));
        assertEquals(0.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("E"));
        // CS(o+a) = 1 operation + 2 fields: the constants X and Y; the private fields of java.lang.Enum are
        // not counted
        assertEquals(3.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES, sources).get("E"));
    }

    public void testEnumFieldsAreNotCountedButRecordComponentsAndPrivateInheritedFieldsAre() {
        final List<PsiFile> sources = addClasses(
                "enum E { X, Y; int own; void e() {} }",
                "record R(int x, int y) { static int S; int sum() { return x + y; } }",
                "class Base { private int hidden; int shown; static int K; }",
                "class Sub extends Base { int own; }");
        final Map<String, Double> csa = calculate(ClassMetrics.CLASS_SIZE_ATTRIBUTES, sources);
        final Map<String, Double> csoa = calculate(ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES, sources);
        final Map<String, Double> naic = calculate(ClassMetrics.NUM_ATTRIBUTES_INHERITED, sources);
        assertEquals(3.0, csa.get("E"));
        assertEquals(4.0, csoa.get("E"));
        assertEquals(0.0, naic.get("E"));
        // The implicit fields of the record's components are its state and still count
        assertEquals(3.0, csa.get("R"));
        assertEquals(4.0, csoa.get("R"));
        assertEquals(0.0, naic.get("R"));
        assertEquals(3.0, csa.get("Base"));
        assertEquals(3.0, csoa.get("Base"));
        assertEquals(0.0, naic.get("Base"));
        assertEquals(3.0, csa.get("Sub"));
        assertEquals(3.0, csoa.get("Sub"));
        assertEquals(2.0, naic.get("Sub"));
    }

    public void testRecordImplicitMembersAreNotCountedButExplicitAccessorIs() {
        // Declared: x() explicitly. Implicit y(), equals, hashCode, toString and the canonical constructor do not count.
        final List<String> names = memberMethodNames("record R(int x, int y) { public int x() { return x; } }", "R");
        assertEquals(1, names.stream().filter("x"::equals).count());
        assertFalse(names.contains("y"));
        assertFalse(names.contains("equals"));
        assertFalse(names.contains("hashCode"));
        assertFalse(names.contains("toString"));
    }

    public void testSizeOperationsCountTheConstructorsTheClassDeclares() {
        // Explicit constructor + m() = 2; NOI skips constructors and has nothing inherited = 0.
        final List<PsiFile> sources = addClasses("class Ctor { Ctor() {} void m() {} }");
        assertEquals(2.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("Ctor"));
        assertEquals(0.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("Ctor"));
    }

    // A record has the accessors of its components, toString, equals and hashCode of its own, so it inherits none of
    // those of its interfaces, abstract or default; nobody wrote them, so they are no members either
    public void testARecordDoesNotInheritTheMethodsThatItHasWithoutWritingThem() {
        final List<PsiFile> sources = addClasses("interface HasName { String name(); }",
                "interface HasSize { default int size() { return 1; } default int other() { return 1; } }",
                "interface Texts { String toString(); }",
                "record R(String name) implements HasName {}",
                "record S(int size) implements HasSize {}",
                "record T(int x) implements Texts {}");
        assertEquals(0.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("R"));
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES, sources).get("R"));
        assertEquals(0.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("R"));
        // other
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("S"));
        assertEquals(1.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("S"));
        assertEquals(0.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("T"));
    }

    public void testModernFixtureOperationCounts() {
        // CS(o)(Modern) = 6: ready, step, arrow, expression, unbraced, create. Object's methods are excluded and there
        // is no explicit constructor. Nothing is inherited, so NOI = 0. Point: sum() only (the accessors and the canonical
        // constructor are implicit, and java.lang.Record is not counted). Op: apply only (java.lang.Enum is not counted).
        final List<PsiFile> sources = List.of(myFixture.addClass(ModernFixture.SOURCE).getContainingFile());
        assertEquals(6.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("Modern"));
        assertEquals(0.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources).get("Modern"));
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("Modern.Point"));
        assertEquals(1.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources).get("Modern.Op"));
    }

    public void testCouplingBetweenObjectsCountsDependenciesAndDependentsOnce() {
        final Map<String, Double> values = calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS,
                "class A { B b; }",
                "class B {}",
                "class C { A a; }");
        // A uses B and is used by C; B is used by A; C uses A
        assertEquals(2.0, values.get("A"));
        assertEquals(1.0, values.get("B"));
        assertEquals(1.0, values.get("C"));
    }

    public void testCouplingBetweenObjectsOfAMutualReferenceCountsEachOtherOnce() {
        final Map<String, Double> values = calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS,
                "class A { B b; }",
                "class B { A a; }");
        // A uses B and is used by B, which is one class: 1; the same for B
        assertEquals(1.0, values.get("A"));
        assertEquals(1.0, values.get("B"));
    }

    // p.Foo is production code; p.FooTest and q.FooIT, under a test root, only use it
    private List<PsiFile> fooAndItsTests() {
        final List<PsiFile> files = new ArrayList<>(addClasses("package p; public class Foo {}"));
        files.add(myFixture.addFileToProject("tests/p/FooTest.java", "package p; public class FooTest { Foo foo; }"));
        files.add(myFixture.addFileToProject("tests/q/FooIT.java", "package q; public class FooIT { p.Foo foo; }"));
        return files;
    }

    public void testTestClassesAreNotDependentsOfProductionClasses() {
        underTestRoot(() -> {
            final List<PsiFile> files = fooAndItsTests();

            assertEquals(0.0, calculate(ClassMetrics.NUM_DEPENDENTS, files).get("p.Foo"));
            assertEquals(0.0, calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files).get("p.Foo"));
            assertEquals(0.0, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS, files).get("p.Foo"));
            assertEquals(0.0, calculate(ClassMetrics.NUM_PACKAGE_DEPENDENTS, files).get("p.Foo"));
        });
    }

    public void testTestClassesKeepTheirOwnDependencies() {
        underTestRoot(() -> {
            final List<PsiFile> files = fooAndItsTests();

            final Map<String, Double> dependencies = calculate(ClassMetrics.NUM_DEPENDENCIES, files);
            assertEquals(1.0, dependencies.get("p.FooTest"));
            assertEquals(1.0, dependencies.get("q.FooIT"));
            final Map<String, Double> coupling = calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files);
            assertEquals(1.0, coupling.get("p.FooTest"));
            assertEquals(1.0, coupling.get("q.FooIT"));
            assertEquals(1.0, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENCIES, files).get("q.FooIT"));
            assertEquals(1.0, calculate(ClassMetrics.NUM_PACKAGE_DEPENDENCIES, files).get("q.FooIT"));
        });
    }

    // p.Bar uses p.Foo; a test of Bar uses Bar and a shared test helper, which uses Foo
    public void testTransitiveDependentsAndCyclesLeaveOutTestClasses() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(addClasses(
                    "package p; public class Foo {}",
                    "package p; public class Bar { Foo foo; }"));
            files.add(myFixture.addFileToProject("tests/p/BarTest.java",
                    "package p; public class BarTest { Bar bar; Helper helper; }"));
            files.add(myFixture.addFileToProject("tests/p/Helper.java",
                    "package p; public class Helper { Foo foo; BarTest test; }"));

            final Map<String, Double> transitiveDependents = calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS, files);
            assertEquals(1.0, transitiveDependents.get("p.Foo"));
            assertEquals(0.0, transitiveDependents.get("p.Bar"));
            // test code depending on test code still counts
            assertEquals(1.0, transitiveDependents.get("p.BarTest"));
            assertEquals(1.0, calculate(ClassMetrics.NUM_DEPENDENTS, files).get("p.Helper"));
            assertEquals(3.0, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENCIES, files).get("p.BarTest"));
            // the two tests form a cycle of their own; the production classes are in none
            final Map<String, Double> cycles = calculate(ClassMetrics.NUM_CYCLIC_DEPENDENCIES, files);
            assertEquals(0.0, cycles.get("p.Foo"));
            assertEquals(0.0, cycles.get("p.Bar"));
            assertEquals(1.0, cycles.get("p.BarTest"));
            assertEquals(1.0, cycles.get("p.Helper"));
            final Map<String, Double> levels = calculate(ClassMetrics.LEVEL_ORDER, files);
            assertEquals(levels.get("p.Bar") + 1, levels.get("p.BarTest"));
        });
    }

    public void testInterfaceDependentsLeaveOutTestImplementations() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(addClasses(
                    "package p; public interface Port {}",
                    "package p; public class Adapter implements Port {}"));
            files.add(myFixture.addFileToProject("tests/p/FakePort.java",
                    "package p; public class FakePort implements Port {}"));

            assertEquals(1.0, calculate(InterfaceMetrics.NUM_DEPENDENTS, files).get("p.Port"));
            assertEquals(1.0, calculate(InterfaceMetrics.COUPLING_BETWEEN_OBJECTS, files).get("p.Port"));
        });
    }

    public void testWithTestsVariantsCountTheTestClassesThatUseAProductionClass() {
        underTestRoot(() -> {
            final List<PsiFile> files = fooAndItsTests();

            assertEquals(2.0, calculate(ClassMetrics.NUM_DEPENDENTS_WITH_TESTS, files).get("p.Foo"));
            assertEquals(2.0, calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, files).get("p.Foo"));
            assertEquals(2.0, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS_WITH_TESTS, files).get("p.Foo"));
            // the base metrics of the same run leave them out
            assertEquals(0.0, calculate(ClassMetrics.NUM_DEPENDENTS, files).get("p.Foo"));
            assertEquals(0.0, calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files).get("p.Foo"));
            assertEquals(0.0, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS, files).get("p.Foo"));
        });
    }

    // p.Foo is used by the production class p.Bar and by the test p.FooTest: the two views differ by 1
    public void testWithTestsVariantsDifferFromTheBaseMetricsByTheTestClasses() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(addClasses(
                    "package p; public class Foo {}",
                    "package p; public class Bar { Foo foo; }"));
            files.add(myFixture.addFileToProject("tests/p/FooTest.java", "package p; public class FooTest { Foo foo; }"));

            assertEquals(1.0, calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files).get("p.Foo"));
            assertEquals(2.0, calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, files).get("p.Foo"));
            assertEquals(1.0, calculate(ClassMetrics.NUM_DEPENDENTS, files).get("p.Foo"));
            assertEquals(2.0, calculate(ClassMetrics.NUM_DEPENDENTS_WITH_TESTS, files).get("p.Foo"));
            assertEquals(1.0, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS, files).get("p.Foo"));
            assertEquals(2.0, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS_WITH_TESTS, files).get("p.Foo"));
        });
    }

    public void testWithTestsVariantsAreTheBaseMetricsWithoutTests() {
        final List<PsiFile> files = addClasses(
                "package p; public class Foo {}",
                "package p; public class Bar { Foo foo; }",
                "package p; public class Baz { Bar bar; }");

        assertEquals(calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files),
                calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, files));
        assertEquals(calculate(ClassMetrics.NUM_DEPENDENTS, files),
                calculate(ClassMetrics.NUM_DEPENDENTS_WITH_TESTS, files));
        assertEquals(calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS, files),
                calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS_WITH_TESTS, files));
        assertEquals(2.0, calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS_WITH_TESTS, files).get("p.Foo"));
    }

    // The same classes as testTransitiveDependentsAndCyclesLeaveOutTestClasses: the test classes are in the chains
    public void testWithTestsTransitiveDependentsFollowTheTestClasses() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(addClasses(
                    "package p; public class Foo {}",
                    "package p; public class Bar { Foo foo; }"));
            files.add(myFixture.addFileToProject("tests/p/BarTest.java",
                    "package p; public class BarTest { Bar bar; Helper helper; }"));
            files.add(myFixture.addFileToProject("tests/p/Helper.java",
                    "package p; public class Helper { Foo foo; BarTest test; }"));

            final Map<String, Double> transitive = calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS_WITH_TESTS, files);
            // Bar, Helper and, through them, BarTest
            assertEquals(3.0, transitive.get("p.Foo"));
            assertEquals(2.0, transitive.get("p.Bar"));
            // a test class used by test classes counts as in the base metric: the two tests use each other
            assertEquals(1.0, transitive.get("p.BarTest"));
            assertEquals(1.0, transitive.get("p.Helper"));
            final Map<String, Double> dependents = calculate(ClassMetrics.NUM_DEPENDENTS_WITH_TESTS, files);
            assertEquals(2.0, dependents.get("p.Foo"));
            assertEquals(1.0, dependents.get("p.Bar"));
            assertEquals(1.0, dependents.get("p.Helper"));
            // a test class keeps its own dependencies in both views
            assertEquals(calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files).get("p.BarTest"),
                    calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, files).get("p.BarTest"));
            assertEquals(2.0, calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, files).get("p.BarTest"));
        });
    }

    // a class that only its tests use is no dependent of anything in production, and is used in the other view
    public void testWithTestsVariantsOfAClassOnlyItsTestsUse() {
        underTestRoot(() -> {
            final List<PsiFile> files = fooAndItsTests();

            final Map<String, Double> coupling = calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, files);
            assertEquals(1.0, coupling.get("p.FooTest"));
            assertEquals(1.0, coupling.get("q.FooIT"));
            final Map<String, Double> dependents = calculate(ClassMetrics.NUM_DEPENDENTS_WITH_TESTS, files);
            assertEquals(0.0, dependents.get("p.FooTest"));
            assertEquals(0.0, dependents.get("q.FooIT"));
        });
    }

    public void testNumInterfacesImplementedFollowsSuperclassesAndSuperinterfaces() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_INTERFACES_IMPLEMENTED,
                "interface I {}",
                "interface J extends I {}",
                "interface K {}",
                "class Base implements K {}",
                "class A extends Base implements J {}");
        assertEquals(1.0, values.get("Base"));  // K
        assertEquals(3.0, values.get("A"));     // J, I (through J) and K (through Base)
    }

    public void testHalsteadEffortOfAClass() {
        // operators: class, int, void, =, +, + (N1 = 6, n1 = 5)   operands: f x 4 (N2 = 4, n2 = 1)
        // length 10, vocabulary 6, volume 10 * log2(6), difficulty 5/2 * 4/1 = 10, effort 100 * log2(6)
        final Map<String, Double> values = calculate(ClassMetrics.HALSTEAD_EFFORT,
                """
                class A {
                    int f;
                    void m() { f = f + f + f; }
                }
                """);
        assertEquals(100.0 * Math.log(6.0) / Math.log(2.0), values.get("A"), 1.0e-9);
    }

    private static final String LINE_METRICS_SRC = """
            package p;
            /** Outer. */
            public class Outer {
                // a comment
                int x;

                static class Inner {
                    /* inner */
                    int y;
                }
                void m() {
                    class Local {
                        int z;
                    }
                }
            }
            """;

    /** Guard: values do not change with the view-based line counting; the same in LF and CRLF. */
    public void testLineMetricsOfNestedAndLocalClassesDoNotDependOnLineSeparators() {
        final PsiFile lf = myFixture.addFileToProject("p/Outer.java", LINE_METRICS_SRC);
        final PsiFile crlf = myFixture.addFileToProject("q/Outer.java",
                LINE_METRICS_SRC.replace("package p;", "package q;").replace("\n", "\r\n"));
        for (String pkg : List.of("p", "q")) {
            final List<PsiFile> files = List.of(pkg.equals("p") ? lf : crlf);
            final String outer = pkg + ".Outer";
            final String inner = pkg + ".Outer.Inner";
            assertClassValues(ClassMetrics.LINES_OF_CODE, files, outer, 10.0, inner, 4.0);
            assertClassValues(ClassMetrics.SOURCE_LINES_OF_CODE, files, outer, 8.0, inner, 3.0);
            assertClassValues(ClassMetrics.COMMENT_LINES_OF_CODE, files, outer, 2.0, inner, 1.0);
            assertClassValues(ClassMetrics.TRUE_COMMENT_RATIO, files, outer, 0.25, inner, 1.0 / 3.0);
            assertEquals(5.0, calculate(MethodMetrics.LINES_OF_CODE, files).get(outer + ".m"));
            assertEquals(5.0, calculate(MethodMetrics.SOURCE_LINES_OF_CODE, files).get(outer + ".m"));
        }
    }

    public void testResponseForClassIgnoresInterfacesAndAnnotations() {
        final Map<String, Double> values = calculate(ClassMetrics.RESPONSE_FOR_CLASS,
                "public interface Contract { void sign(); int version(); }",
                "public @interface Marker { String value() default \"\"; }",
                "public class Real { void a() { b(); } void b() { } }");
        assertEquals(Map.of("Real", 2.0), values);
    }

    public void testResponseForClassDoesNotCountArrayCreationsAsConstructors() {
        final Map<String, Double> values = calculate(ClassMetrics.RESPONSE_FOR_CLASS,
                "class Plain {}",
                "class Arrays1 { Object[] a() { return new Object[] {\"x\"}; } int[] b() { return new int[2]; }"
                        + " Plain[] c() { return new Plain[1]; } }",
                "class Creates { Plain a() { return new Plain(); } }");
        assertEquals(3.0, values.get("Arrays1"));
        assertEquals(2.0, values.get("Creates")); // a and the implicit constructor of Plain
    }

    public void testResponseForClassDoesNotCountANewWithUnresolvedConstructorOfAClassWithConstructors() {
        // new Bag<>(c) with a Collection<?> does not resolve to one of the two overloads: no constructor counts
        final Map<String, Double> values = calculate(ClassMetrics.RESPONSE_FOR_CLASS,
                "class Bag<E> { Bag(java.util.Collection<? extends E> c) { } Bag(Iterable<? extends E> i) { } }",
                "class Uses { Object a(java.util.Collection<?> c) { return new Bag<>(c); } }");
        assertEquals(1.0, values.get("Uses"));
    }

    public void testResponseForClassCountsTheBaseOfAnAnonymousClass() {
        // the anonymous class adds the written constructor of its base, or the base itself if it has none (the same
        // element as a plain new of it: C1 is m and A0); an interface adds nothing
        final Map<String, Double> values = calculate(ClassMetrics.RESPONSE_FOR_CLASS,
                "class A { A(int x) { } }",
                "class C { Object m() { return new A(1) { }; } }",
                "class A0 { }",
                "class C0 { Object m() { return new A0() { }; } }",
                "class C1 { Object m() { Object o = new A0() { }; return new A0(); } }",
                "class R { Object m() { return new Runnable() { public void run() { } }; } }");
        assertEquals(values.toString(), 2.0, values.get("C"));
        assertEquals(values.toString(), 2.0, values.get("C0"));
        assertEquals(values.toString(), 2.0, values.get("C1"));
        assertEquals(values.toString(), 1.0, values.get("R"));
    }

    public void testResponseForClassCountsTheArgumentsOfAnAnonymousClass() {
        // the arguments of new A(...) { } are code of C and only the body is that of the anonymous class, whose calls
        // are left out: C is m, A(int) and foo
        final Map<String, Double> values = calculate(ClassMetrics.RESPONSE_FOR_CLASS,
                "class A { A(int x) { } }",
                "class F { static int foo() { return 1; } static int bar() { return 1; } }",
                "class C { Object m() { return new A(F.foo()) { int b = F.bar(); }; } }");
        assertEquals(values.toString(), 3.0, values.get("C"));
    }

    // The help counts the methods resolved from the method calls of the class. A method reference is no call (as
    // for Number of method calls): Refs is all and forEach, not Helper.log. An enum constant with arguments calls
    // the constructor of its enum, a method declared in it and so counted already, and its arguments are code of the
    // enum: Level is Level(int) and Helper.weight, and the arguments of HIGH, written before its body, count too
    // (Helper.bonus), while the calls inside that body, an anonymous class, are left out (Helper.log)
    public void testResponseForClassCountsNoMethodReferenceAndTheArgumentsOfEnumConstants() {
        final Map<String, Double> values = calculate(ClassMetrics.RESPONSE_FOR_CLASS,
                "class Helper { static void log(String s) { } static int weight() { return 1; }"
                        + " static int bonus() { return 2; } }",
                "class Refs { void all(java.util.List<String> list) { list.forEach(Helper::log); } }",
                "enum Level { LOW(Helper.weight()), HIGH(Helper.bonus()) { void say() { Helper.log(\"high\"); } };"
                        + " final int w; Level(int w) { this.w = w; } }");
        assertEquals(values.toString(), 2.0, values.get("Refs"));
        assertEquals(values.toString(), 3.0, values.get("Level"));
    }

    public void testLackOfCohesionLinksMethodsThroughMethodReferences() {
        final Map<String, Double> values = calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS, """
                import java.util.ArrayList;
                import java.util.List;
                class ByRef {
                    final List<String> items = new ArrayList<>();
                    void printAll() { items.forEach(this::print); }
                    void print(String s) { System.out.println(s); }
                }
                class ByCall {
                    final List<String> items = new ArrayList<>();
                    void printAll() { items.forEach(s -> print(s)); }
                    void print(String s) { System.out.println(s); }
                }
                """);
        assertEquals(1.0, values.get("ByCall"));
        assertEquals(1.0, values.get("ByRef"));
    }

    public void testLackOfCohesionIgnoresMethodsWithoutBody() {
        final Map<String, Double> values = calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS, """
                abstract class Template { abstract void fill(); protected abstract int size(); }
                abstract class Mixed {
                    int n;
                    abstract void fill();
                    void a() { n++; }
                    void b() { n--; }
                    void empty() { }
                }
                """);
        assertEquals(0.0, values.get("Template"));
        assertEquals(1.0, values.get("Mixed"));
    }

    // The fields of a record are the implicit fields of its components: getFields() gives the same LightRecordField
    // that a use of the component in a method resolves to, so two methods that use x are linked, and the one that
    // uses y stands apart. LCOM4 2; TCC and LCC: of the pairs (doubled, next), (doubled, other) and (next, other),
    // only the first shares a field, 1/3
    public void testCohesionLinksTheMethodsOfARecordThroughTheImplicitFieldOfAComponent() {
        final List<PsiFile> files = addClasses("""
                record R(int x, int y) {
                    int doubled() { return x * 2; }
                    int next() { return x + 1; }
                    int other() { return y; }
                }
                """);
        final PsiClass record = ((PsiJavaFile) files.get(0)).getClasses()[0];
        final PsiReferenceExpression use = PsiTreeUtil.findChildOfType(
                record.findMethodsByName("doubled", false)[0].getBody(), PsiReferenceExpression.class);
        assertNotNull(use);
        final PsiElement target = use.resolve();
        assertInstanceOf(target, LightRecordField.class);
        assertSame(record.findFieldByName("x", false), target);
        assertTrue(List.of(record.getFields()).contains(target));

        assertEquals(2.0, calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS, files).get("R"));
        assertEquals(1.0 / 3, calculate(ClassMetrics.TIGHT_CLASS_COHESION, files).get("R"), 1e-9);
        assertEquals(1.0 / 3, calculate(ClassMetrics.LOOSE_CLASS_COHESION, files).get("R"), 1e-9);
    }

    private static final String OUTER_WITH_INTERFACE = """
            class Outer {
                void m() { a(); }
                void a() { }
                interface Hook { default void run() { x(); x(); x(); } void x(); }
            }
            """;

    public void testOperationSizeAndMessagePassingIgnoreNestedInterfaces() {
        final List<PsiFile> files = addClasses(OUTER_WITH_INTERFACE);
        assertEquals(Map.of("Outer", 0.5), calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, files));
        assertEquals(Map.of("Outer", 1.0), calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, files));
        assertEquals(Map.of("Outer", 1.0), calculate(ClassMetrics.MESSAGE_PASSING_COUPLING, files));
    }

    public void testOperationSizeCountsOnlyTheStatementsOfMethods() {
        final String source = """
                import java.util.HashMap;
                import java.util.Map;
                class R {
                    static final Map<String, Integer> M = new HashMap<>();
                    static { M.put("a", 1); M.put("b", 2); M.put("c", 3); M.put("d", 4); }
                    int size() { return M.size(); }
                }
                """;
        final List<PsiFile> files = addClasses(source);
        assertEquals(1.0, calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, files).get("R"));
        assertEquals(1.0, calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, files).get("R"));
    }

    public void testOperationSizeHasNoValueWithoutAMethodWithABody() {
        final List<PsiFile> files = addClasses("abstract class N { abstract void m(); }");
        assertFalse(calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, files).containsKey("N"));
        assertFalse(calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, files).containsKey("N"));
    }

    public void testOperationSizeLeavesOutTheMethodsOfAnonymousClassesOfFields() {
        final List<PsiFile> files = addClasses("""
                class F {
                    Runnable r = new Runnable() { public void run() { a(); b(); c(); } };
                    void m() { x(); }
                    void a() {} void b() {} void c() {} void x() {}
                }
                """);
        // the operations of F are m, a, b, c and x, as for OCavg: run is not one, and its statements do not count
        assertEquals(Map.of("F", 0.2), calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, files));
        assertEquals(Map.of("F", 1.0), calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, files));
    }

    public void testOperationSizeLeavesOutTheBodiesOfEnumConstants() {
        final List<PsiFile> files = addClasses("enum Kind { A { int w() { return 1; } }; abstract int w(); }");
        // Kind has no method with a body of its own: OCavg publishes nothing, nor do OSavg and OSmax
        assertEquals(Map.of(), calculate(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, files));
        assertEquals(Map.of(), calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, files));
        assertEquals(Map.of(), calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, files));
    }

    public void testHalsteadOfAClassLeavesOutItsNestedClasses() {
        final Map<String, Double> values = calculate(ClassMetrics.HALSTEAD_LENGTH,
                "class Outer9 { static class Inner { int v; void bump() { v++; } } }");
        assertEquals(1.0, values.get("Outer9"));
        assertEquals(6.0, values.get("Outer9.Inner"));
    }

    public void testHalsteadDoesNotCountAnEnumConstantAsAnInitializedVariable() {
        // operator: enum; the constants have no initializer, so no = and no operands
        final Map<String, Double> values = calculate(ClassMetrics.HALSTEAD_LENGTH,
                "enum Color { RED, GREEN, BLUE }");
        assertEquals(1.0, values.get("Color"));
    }

    public void testPercentFieldsJavadocedIgnoresTheImplicitFieldsOfARecord() {
        final Map<String, Double> values = calculate(ClassMetrics.PERCENT_FIELDS_JAVADOCED,
                "record P(int x, int y) { /** Origin. */ static final P ORIGIN = new P(0, 0); }");
        assertEquals(1.0, values.get("P"));
    }

    public void testAnEnumIsNotAnAbstractClass() {
        final PsiClass withAbstractMethod = myFixture.addClass(
                "enum Kind { A { int w() { return 1; } }; abstract int w(); }");
        assertFalse(ClassTraits.isAbstract(withAbstractMethod));
        assertTrue(ClassTraits.isAbstract(myFixture.addClass("abstract class Base { }")));
    }

    public void testOperationSizeAndAttributeSizeHaveTheTypeOfTheirCounterparts() {
        assertEquals(stau.metro.core.Aggregation.NONE, ClassMetrics.MAXIMUM_OPERATION_SIZE.getAggregation());
        assertEquals(stau.metro.core.Aggregation.SUM,
                stau.metro.metrics.interfaces.InterfaceMetrics.INTERFACE_SIZE_ATTRIBUTES.getAggregation());
    }

    public void testAMemberOfAnAnonymousClassAddsItsStatementsToTheContainingClass() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_STATEMENTS, """
                class Host {
                    void m() {
                        new Runnable() {
                            class Helper { void h() { int a = 1; } }
                            public void run() { }
                        };
                    }
                }
                """);
        assertEquals(Map.of("Host", 2.0), values);
    }

    public void testLineAndCommentMetricsOfAClassWithANestedClass() {
        final List<PsiFile> files = addClasses("""
                class Outer {
                    // line comment
                    /* block
                       comment */
                    /** doc */
                    int a;

                    class Inner {
                        // inner line
                        /** inner
                          * doc */
                        int b;
                    }

                    /** outer doc */
                    int c; // trailing
                }
                """);
        final Map<String, Map<String, Double>> actual = new LinkedHashMap<>();
        actual.put("LINES_OF_CODE", calculate(ClassMetrics.LINES_OF_CODE, files));
        actual.put("SOURCE_LINES_OF_CODE", calculate(ClassMetrics.SOURCE_LINES_OF_CODE, files));
        actual.put("COMMENT_LINES_OF_CODE", calculate(ClassMetrics.COMMENT_LINES_OF_CODE, files));
        actual.put("JAVADOC_LINES_OF_CODE", calculate(ClassMetrics.JAVADOC_LINES_OF_CODE, files));
        actual.put("COMMENT_RATIO", calculate(ClassMetrics.COMMENT_RATIO, files));
        actual.put("TRUE_COMMENT_RATIO", calculate(ClassMetrics.TRUE_COMMENT_RATIO, files));
        assertEquals(Map.of(
                "LINES_OF_CODE", Map.of("Outer", 9.0, "Outer.Inner", 6.0),
                "SOURCE_LINES_OF_CODE", Map.of("Outer", 4.0, "Outer.Inner", 3.0),
                "COMMENT_LINES_OF_CODE", Map.of("Outer", 6.0, "Outer.Inner", 3.0),
                "JAVADOC_LINES_OF_CODE", Map.of("Outer", 2.0, "Outer.Inner", 2.0),
                "COMMENT_RATIO", Map.of("Outer", 2.0 / 3.0, "Outer.Inner", 0.5),
                "TRUE_COMMENT_RATIO", Map.of("Outer", 1.25, "Outer.Inner", 1.0)), actual);
    }

    public void testInnerClassesSkipTheOnesThatNobodyWrote() {
        GeneratedMembers.addNestedClass(getTestRootDisposable(), "Built", "BuiltBuilder");
        final List<PsiFile> files = addClasses("class Built { int a; interface Part { } }");
        assertEquals(2, ((PsiJavaFile) files.get(0)).getClasses()[0].getInnerClasses().length);
        assertEquals(1.0, calculate(ClassMetrics.NUM_INNER_CLASSES, files).get("Built"));
    }

    public void testCommandsAndOverriddenOperationsSkipGeneratedMethods() {
        // adds to class G a generated void method and a generated override of the concrete Base.run
        final PsiAugmentProvider provider = new PsiAugmentProvider() {
            @Override
            protected <Psi extends PsiElement> @NotNull List<Psi> getAugments(@NotNull PsiElement element,
                                                                             @NotNull Class<Psi> type,
                                                                             @Nullable String nameHint) {
                if (!(element instanceof PsiClass aClass) || !"G".equals(aClass.getName())
                        || type != PsiMethod.class) {
                    return List.of();
                }
                final List<Psi> methods = new ArrayList<>();
                for (String name : List.of("generated", "run")) {
                    methods.add(type.cast(new LightMethodBuilder(aClass.getManager(), name)
                            .setContainingClass(aClass)
                            .setMethodReturnType(PsiTypes.voidType())
                            .addModifier(PsiModifier.PUBLIC)));
                }
                return methods;
            }
        };
        PsiAugmentProvider.EP_NAME.getPoint().registerExtension(provider, getTestRootDisposable());
        final List<PsiFile> files = addClasses("class Base { public void run() {} }",
                "class G extends Base { void written() {} }");
        final PsiClass g = ((PsiJavaFile) files.get(1)).getClasses()[0];
        assertEquals(3, g.getMethods().length);
        assertEquals(1.0, calculate(ClassMetrics.NUM_COMMANDS, files).get("G"));
        assertEquals(0.0, calculate(ClassMetrics.NUM_OPERATIONS_OVERRIDDEN, files).get("G"));
    }

    private void assertClassValues(stau.metro.core.Metric metric, List<PsiFile> files, String outer,
                                   double outerValue, String inner, double innerValue) {
        final Map<String, Double> values = calculate(metric, files);
        assertEquals(Set.of(outer, inner), values.keySet());
        assertEquals(outerValue, values.get(outer), 1e-9);
        assertEquals(innerValue, values.get(inner), 1e-9);
    }

    // Like the main traversal: a file of the scope outside the project content adds no dependency
    public void testDependencyMapSkipsFilesOutsideTheContent() throws IOException {
        final PsiFile a = myFixture.addClass("package p; public class A {}").getContainingFile();
        final VirtualFile outside = WriteAction.computeAndWait(() -> {
            // the root of the temporary file system, above the /src content root
            final VirtualFile root = a.getVirtualFile().getParent().getParent().getParent();
            final VirtualFile file = root.createChildDirectory(this, "outside").createChildData(this, "B.java");
            VfsUtil.saveText(file, "package q; public class B { p.A a; }");
            return file;
        });
        try {
            assertFalse(ProjectFileIndex.getInstance(getProject()).isInContent(outside));
            final AnalysisScope scope = new AnalysisScope(getProject(), List.of(a.getVirtualFile(), outside));

            assertEquals(0.0, calculate(ClassMetrics.NUM_DEPENDENTS, scope, List.of(a)).get("p.A"));
        } finally {
            WriteAction.runAndWait(() -> outside.getParent().delete(this));
        }
    }

    // each TODO counts in the innermost class with a row that holds it, so the rows add up to the file
    public void testATodoCountsOnlyInTheClassThatHoldsIt() {
        final List<PsiFile> files = addClasses("""
                class Outer {
                    // TODO in the class
                    void m() {
                        // TODO in a method
                        new Object() { void f() { /* TODO in an anonymous class */ } };
                        class Local { /* TODO in a local class */ }
                    }
                    static class Inner {
                        // TODO in a nested class
                        @interface Note { /* TODO in an annotation type, which has no row */ }
                    }
                    interface Port { /* TODO in a nested interface */ }
                }
                """);

        assertEquals(Map.of("Outer", 4.0, "Outer.Inner", 2.0), calculate(ClassMetrics.TODO_COMMENT_COUNT, files));
        assertEquals(Map.of("Outer.Port", 1.0),
                calculate(InterfaceMetrics.TODO_COMMENT_COUNT, files));
    }

    // JLS 8.2: hook is inherited in its package only, and not through a class of another package
    public void testAMethodWithPackageAccessIsInheritedInItsPackageOnly() {
        final List<PsiFile> sources = addClasses(
                "package q; public class Base { void hook() {} public void open() {} }",
                "package q; public class Near extends Base {}",
                "package p; public class Far extends q.Base {}",
                "package q; public class Back extends p.Far {}");
        assertEquals(Map.of("q.Base", 0.0, "q.Near", 2.0, "p.Far", 1.0, "q.Back", 1.0),
                calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, sources));
        assertEquals(Map.of("q.Base", 2.0, "q.Near", 2.0, "p.Far", 1.0, "q.Back", 1.0),
                calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, sources));
    }

    // A nested annotation type has no row, and the class around it leaves its lines, comments and code out as it does
    // for the nested classes with one; a class nested in the annotation type has its own row
    public void testTheLinesOfANestedAnnotationTypeCountForNoClass() {
        final List<PsiFile> files = addClasses(
                """
                class A {
                    int x;
                    /** doc */
                    @interface N {
                        // comment
                        int value() default 1;
                        class InN {
                            int y;
                        }
                    }
                }
                """);
        assertEquals(Map.of("A", 3.0, "A.N.InN", 3.0), calculate(ClassMetrics.LINES_OF_CODE, files));
        assertEquals(Map.of("A", 3.0, "A.N.InN", 3.0), calculate(ClassMetrics.SOURCE_LINES_OF_CODE, files));
        assertEquals(Map.of("A", 0.0, "A.N.InN", 0.0), calculate(ClassMetrics.COMMENT_LINES_OF_CODE, files));
        assertEquals(Map.of("A", 0.0, "A.N.InN", 0.0), calculate(ClassMetrics.JAVADOC_LINES_OF_CODE, files));
        assertEquals(Map.of(), calculate(InterfaceMetrics.LINES_OF_CODE, files));
    }
}
