package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.dependency.TypeDependencyCalculator;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/// The Kotlin classes in the dependency map ([KotlinDependencyCollector]) and the `class.*` and `interface.*` metrics
/// of the map over them, by the table "Qué es una dependencia" of the design.
public class KotlinDependenciesTest extends MetricTestCase {

    private static final String PRELUDE = """
            package p
            class D; class D2
            object Obj { fun go() {}; val v = 1 }
            fun top() {}
            fun make() = V2()
            class V2 { operator fun plus(o: V2) = this }
            typealias Alias = D
            annotation class An
            enum class E { X }
            interface I
            class H { companion object { fun make() = 1 } }
            """;

    private static final String MIXED_JAVA = """
            package p;
            public class A { public static void s() {} public q.K k; void useTop() { q.KKt.top(); } }
            """;

    private static final String MIXED_KOTLIN = """
            package q
            import p.A
            class K(val a: A) { fun m() { A.s(); top() } }
            interface I
            class Impl : I
            object O { val k: K? = null }
            fun top() { O.k }
            """;

    // ---------------------------------------------------------------- the rules

    private Map<String, Double> dependencies(Metric metric, String code) {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", PRELUDE + code + "\n");
        return calculate(metric, List.of(file));
    }

    private void assertDependencies(double expected, String code) {
        assertDependencies(expected, "p.C", code);
    }

    private void assertDependencies(double expected, String key, String code) {
        final Map<String, Double> values = dependencies(ClassMetrics.NUM_DEPENDENCIES, code);
        assertEquals(values.toString(), Double.valueOf(expected), values.get(key));
    }

    public void testThePropertyType() {
        assertDependencies(1, "class C { val d: D? = null }");
    }

    public void testTheParameterTypesAndTheirTypeArguments() {
        assertDependencies(2, "class C { fun m(x: List<D>, y: Array<D2>) {} }");
    }

    public void testAConstructorCallInABody() {
        assertDependencies(1, "class C { fun m() = D() }");
    }

    public void testAConstructorCallInAnInitializer() {
        assertDependencies(1, "class C { val x = D() }");
    }

    public void testASupertype() {
        assertDependencies(1, "class C : I");
    }

    public void testAnObjectFunction() {
        assertDependencies(1, "class C { fun m() { Obj.go() } }");
    }

    public void testATopLevelFunctionIsOfTheFileClass() {
        assertDependencies(1, "class C { fun m() { top() } }");
    }

    public void testTheFileClassAndAnObjectProperty() {
        assertDependencies(2, "class C { fun m() { top(); Obj.v } }");
    }

    public void testATypeAliasIsTheTypeItNames() {
        assertDependencies(1, "class C { fun m(a: Alias, d: D) {} }");
    }

    public void testAnAnnotation() {
        assertDependencies(1, "@An class C");
    }

    public void testAnEnumEntryIsTheEnum() {
        assertDependencies(1, "class C { fun m() = E.X }");
    }

    public void testAnIsCheck() {
        assertDependencies(1, "class C { fun m(x: Any) = x is D }");
    }

    public void testACast() {
        assertDependencies(1, "class C { fun m(x: Any) = x as D2 }");
    }

    public void testAClassLiteral() {
        assertDependencies(1, "class C { fun m() = D::class }");
    }

    public void testAFunctionReference() {
        assertDependencies(1, "class C { fun m() = ::top }");
    }

    public void testAnOperatorIsAUseOfTheClassOfItsFunction() {
        assertDependencies(2, "class C { fun m() = make() + make() }");
    }

    public void testACompanionFunctionIsOfTheClassOfTheCompanion() {
        final Map<String, Double> values = dependencies(ClassMetrics.NUM_DEPENDENTS,
                "class C { fun m() = H.make() }");
        assertEquals(values.toString(), 1.0, values.get("p.H"));
        assertEquals(values.toString(), 1.0, values.get("p.H.Companion"));
    }

    public void testCompiledTargetsAreNoDependencies() {
        assertDependencies(0, "class C { fun m(s: String, l: List<Int>) = s.length + l.size }");
    }

    public void testTheClassItselfIsNoDependency() {
        assertDependencies(0, "class C { fun m() { val c: C? = null } }");
    }

    public void testKDocIsNoUse() {
        assertDependencies(0, "/** See [D]. */ class C");
    }

    public void testANestedClassIsADependentOfItsOwn() {
        final Map<String, Double> values = dependencies(ClassMetrics.NUM_DEPENDENCIES,
                "class C { class N { val d: D? = null } }");
        assertEquals(values.toString(), 0.0, values.get("p.C"));
        assertEquals(values.toString(), 1.0, values.get("p.C.N"));
    }

    public void testAnObjectExpressionIsPartOfItsClass() {
        assertDependencies(1, "class C { fun m() { val o = object { val d = D() } } }");
    }

    public void testTheBodyOfAnEnumEntryIsPartOfTheEnum() {
        assertDependencies(1, "enum class C { X { override fun f() { D() } }; open fun f() {} }");
    }

    public void testAnImportIsNoUse() {
        myFixture.addFileToProject("p/K.kt", PRELUDE);
        final PsiFile file = myFixture.addFileToProject("r/R.kt", "package r\nimport p.D\nclass R\n");
        final Map<String, Double> values = calculate(ClassMetrics.NUM_DEPENDENCIES, List.of(file));
        assertEquals(values.toString(), 0.0, values.get("r.R"));
    }

    public void testAnInterface() {
        final Map<String, Double> values = dependencies(InterfaceMetrics.NUM_DEPENDENCIES,
                "interface C { fun m(d: D) }");
        assertEquals(values.toString(), 1.0, values.get("p.C"));
    }

    public void testAnExtensionIsOfTheFileClass() {
        assertDependencies(0, "fun C.ext() = D()\nclass C");
    }

    // ---------------------------------------------------------------- a companion object is part of its class

    // The example of the issue: the class reads a constant of its companion and the companion builds the class
    private static final String FOO = """
            package f
            class Foo private constructor(val tag: String) {
                fun log() = println(TAG)
                companion object {
                    const val TAG = "Foo"
                    fun create() = Foo(TAG)
                }
            }
            """;

    private static final String USERS = """
            package f
            class D
            class Holder { companion object { fun make() = D(); class Nested { val h: Holder? = null } } }
            class User { fun m() = Holder.make() }
            interface Api { companion object { fun d() = D() } }
            """;

    private static final List<MetricDefinition> COMPANION_METRICS = List.of(ClassMetrics.NUM_DEPENDENCIES,
            ClassMetrics.NUM_DEPENDENTS, ClassMetrics.COUPLING_BETWEEN_OBJECTS, ClassMetrics.NUM_CYCLIC_DEPENDENCIES,
            ClassMetrics.NUM_TRANSITIVE_DEPENDENCIES, ClassMetrics.NUM_TRANSITIVE_DEPENDENTS);

    public void testACompanionAndItsClassAreNoDependencyOfEachOther() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("f/Foo.kt", FOO));
        for (final MetricDefinition metric : COMPANION_METRICS) {
            final Map<String, Double> values = calculate(metric, files);
            assertEquals(metric.getId() + " in " + values, 0.0, values.get("f.Foo"));
            assertEquals(metric.getId() + " in " + values, 0.0, values.get("f.Foo.Companion"));
        }
    }

    public void testWhatACompanionUsesAndWhatUsesItCountsForItsClass() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("f/U.kt", USERS));
        final Map<String, Double> dependencies = calculate(ClassMetrics.NUM_DEPENDENCIES, files);
        assertValues(dependencies,
                new String[]{"f.Holder", "f.Holder.Companion", "f.User", "f.Holder.Companion.Nested"},
                new double[]{1, 1, 1, 1});
        final Map<String, Double> dependents = calculate(ClassMetrics.NUM_DEPENDENTS, files);
        assertValues(dependents, new String[]{"f.Holder", "f.Holder.Companion", "f.D"}, new double[]{2, 2, 2});
        final Map<String, Double> ofInterfaces = calculate(InterfaceMetrics.NUM_DEPENDENCIES, files);
        assertValues(ofInterfaces, new String[]{"f.Api"}, new double[]{1});
        // the companion of an interface takes the values of the interface, which are no values of a class, and is
        // no interface itself
        assertNull(dependencies.toString(), dependencies.get("f.Api.Companion"));
        assertNull(ofInterfaces.toString(), ofInterfaces.get("f.Api.Companion"));
    }

    public void testAMemberOfACompanionIsOfItsClassForJavaToo() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("f/Foo.kt", FOO),
                myFixture.addFileToProject("f/J.java", """
                        package f;
                        public class J { Object m() { return Foo.Companion.create(); } String t() { return Foo.TAG; } }
                        """),
                myFixture.addFileToProject("f/JTag.java", """
                        package f;
                        public class JTag { String t() { return Foo.TAG; } }
                        """));
        assertValues(calculate(ClassMetrics.NUM_DEPENDENCIES, files),
                new String[]{"f.J", "f.JTag", "f.Foo", "f.Foo.Companion"}, new double[]{1, 1, 0, 0});
        assertValues(calculate(ClassMetrics.NUM_DEPENDENTS, files),
                new String[]{"f.Foo", "f.Foo.Companion"}, new double[]{2, 2});
    }

    // ---------------------------------------------------------------- the variants that count the test classes

    public void testKotlinWithTestsVariantsCountTheTestClassesThatUseAProductionClass() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(List.of(
                    myFixture.addFileToProject("f/Foo.kt", FOO),
                    myFixture.addFileToProject("f/Bar.kt", "package f\nclass Bar { val foo: Foo? = null }\n"),
                    myFixture.addFileToProject("tests/f/FooTest.kt", "package f\nclass FooTest { val foo: Foo? = null }\n"),
                    myFixture.addFileToProject("tests/g/FooIT.java", "package g; public class FooIT { f.Foo foo; }")));

            assertValues(calculate(ClassMetrics.NUM_DEPENDENTS, files), new String[]{"f.Foo"}, new double[]{1});
            assertValues(calculate(ClassMetrics.NUM_DEPENDENTS_WITH_TESTS, files), new String[]{"f.Foo"},
                    new double[]{3});
            assertValues(calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files), new String[]{"f.Foo"},
                    new double[]{1});
            assertValues(calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, files),
                    new String[]{"f.Foo", "f.FooTest", "g.FooIT"}, new double[]{3, 1, 1});
            assertValues(calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS, files), new String[]{"f.Foo"},
                    new double[]{1});
            assertValues(calculate(ClassMetrics.NUM_TRANSITIVE_DEPENDENTS_WITH_TESTS, files),
                    new String[]{"f.Foo"}, new double[]{3});
        });
    }

    // the use of a member of the companion from a test counts for the class, as for the base metrics
    public void testKotlinWithTestsVariantsTakeTheUsesOfACompanionFromTestsForItsClass() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>(List.of(
                    myFixture.addFileToProject("f/Foo.kt", FOO),
                    myFixture.addFileToProject("tests/f/FooTest.kt", "package f\nclass FooTest { fun m() = Foo.create() }\n")));

            assertValues(calculate(ClassMetrics.NUM_DEPENDENTS, files),
                    new String[]{"f.Foo", "f.Foo.Companion"}, new double[]{0, 0});
            assertValues(calculate(ClassMetrics.NUM_DEPENDENTS_WITH_TESTS, files),
                    new String[]{"f.Foo", "f.Foo.Companion"}, new double[]{1, 1});
        });
    }

    public void testTheValuesOfAClassWithACompanionAreThoseOfItsJavaTwin() {
        final List<PsiFile> files = new ArrayList<>(List.of(myFixture.addFileToProject("f/Foo.kt", FOO),
                myFixture.addFileToProject("f/J.java", """
                        package f;
                        public class J { Object m() { return Foo.Companion.create(); } }
                        """),
                myFixture.addFileToProject("fj/Foo.java", """
                        package fj;
                        public class Foo { public static final String TAG = "Foo"; private final String tag;
                            private Foo(String tag) { this.tag = tag; } public String getTag() { return tag; }
                            void log() { System.out.println(TAG); }
                            public static Foo create() { return new Foo(TAG); } }
                        """),
                myFixture.addFileToProject("fj/J.java", """
                        package fj;
                        public class J { Object m() { return Foo.create(); } }
                        """)));
        for (final MetricDefinition metric : mapMetrics(ClassMetrics.ALL)) {
            final Map<String, Double> values = calculate(metric, files);
            for (final String name : new String[]{"Foo", "J"}) {
                assertNotNull(metric.getId() + " of " + name + " in " + values, values.get("f." + name));
                assertEquals(metric.getId() + " of " + name + " in " + values,
                        values.get("fj." + name), values.get("f." + name));
            }
        }
    }

    // ---------------------------------------------------------------- one graph with Java

    private List<PsiFile> addMixed() {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("p/A.java", MIXED_JAVA));
        files.add(myFixture.addFileToProject("q/K.kt", MIXED_KOTLIN));
        return files;
    }

    private void assertValues(Map<String, Double> values, String[] keys, double[] expected) {
        for (int i = 0; i < keys.length; i++) {
            assertEquals(keys[i] + " in " + values, Double.valueOf(expected[i]), values.get(keys[i]));
        }
    }

    public void testKotlinAndJavaShareOneGraph() {
        final List<PsiFile> files = addMixed();
        assertValues(calculate(ClassMetrics.NUM_DEPENDENCIES, files),
                new String[]{"q.K", "q.Impl", "q.O", "p.A"}, new double[]{2, 1, 1, 2});
        assertValues(calculate(ClassMetrics.NUM_DEPENDENTS, files),
                new String[]{"q.K", "q.O", "q.Impl", "p.A"}, new double[]{2, 1, 0, 1});
        assertValues(calculate(ClassMetrics.COUPLING_BETWEEN_OBJECTS, files),
                new String[]{"q.K", "q.O", "p.A"}, new double[]{3, 2, 2});
        assertValues(calculate(ClassMetrics.NUM_CYCLIC_DEPENDENCIES, files),
                new String[]{"q.K", "p.A", "q.O", "q.Impl"}, new double[]{3, 3, 3, 0});
        assertValues(calculate(InterfaceMetrics.NUM_DEPENDENTS, files),
                new String[]{"q.I"}, new double[]{1});
    }

    // The metrics of the dependency map of the level: those of the Java computation read from the map
    private static List<MetricDefinition> mapMetrics(List<MetricDefinition> all) {
        return all.stream().filter(metric -> metric.getInputs().contains(DependencyMap.INPUT)
                && metric.createComputation() instanceof TypeDependencyCalculator).toList();
    }

    public void testTheValuesAreThoseOfTheSameGraphInJava() {
        final List<PsiFile> files = addMixed();
        files.add(myFixture.addFileToProject("pj/A.java",
                "package pj; public class A { public static void s() {} public qj.K k; "
                        + "void useTop() { qj.KKt.top(); } }"));
        files.add(myFixture.addFileToProject("qj/K.java",
                "package qj; import pj.A; public class K { public final A a; "
                        + "public K(A a) { this.a = a; } void m() { A.s(); KKt.top(); } }"));
        files.add(myFixture.addFileToProject("qj/I.java", "package qj; public interface I {}"));
        files.add(myFixture.addFileToProject("qj/Impl.java", "package qj; public class Impl implements I {}"));
        files.add(myFixture.addFileToProject("qj/O.java", "package qj; public class O { public static K k = null; }"));
        files.add(myFixture.addFileToProject("qj/KKt.java",
                "package qj; public final class KKt { public static void top() { Object k = O.k; } }"));

        final List<MetricDefinition> classMetrics = mapMetrics(ClassMetrics.ALL);
        assertEquals(13, classMetrics.size());
        for (final MetricDefinition metric : classMetrics) {
            final Map<String, Double> values = calculate(metric, files);
            for (final String name : new String[]{"K", "O", "Impl"}) {
                assertNotNull(metric.getId() + " of " + name + " in " + values, values.get("q." + name));
                assertEquals(metric.getId() + " of " + name + " in " + values,
                        values.get("qj." + name), values.get("q." + name));
            }
            assertNotNull(metric.getId() + " of A in " + values, values.get("p.A"));
            assertEquals(metric.getId() + " of A in " + values, values.get("pj.A"), values.get("p.A"));
        }
        final List<MetricDefinition> interfaceMetrics = mapMetrics(InterfaceMetrics.ALL);
        assertEquals(10, interfaceMetrics.size());
        for (final MetricDefinition metric : interfaceMetrics) {
            final Map<String, Double> values = calculate(metric, files);
            assertNotNull(metric.getId() + " in " + values, values.get("q.I"));
            assertEquals(metric.getId() + " of I in " + values, values.get("qj.I"), values.get("q.I"));
        }
    }

    // close() overrides a Kotlin function and a Java method of the project, so that a reference to it may resolve to
    // one target or to both
    public void testTwoRunsGiveTheSameValues() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("x/Both.kt", """
                package x
                interface KI { fun close() }
                class Res : KI, JBase { override fun close() {} }
                class Uses { fun m(r: Res) { r.close() } }
                """), myFixture.addFileToProject("x/JBase.java", """
                package x;
                public interface JBase { void close(); }
                """));
        for (final Metric metric : List.of(ClassMetrics.NUM_DEPENDENCIES, ClassMetrics.NUM_DEPENDENTS,
                MethodMetrics.NUM_TIMES_CALLED, MethodMetrics.NUM_TIMES_CALLED_PRODUCT)) {
            final Map<String, Double> first = calculate(metric, files);
            assertFalse(first.isEmpty());
            assertEquals(metric.getId(), first, calculate(metric, files));
        }
    }

    public void testTheDependenciesMayBeAnySourceClass() {
        final List<PsiFile> files = addMixed();
        final List<PsiFile> kotlin = List.of(files.get(1));
        final Map<String, Double> values = calculate(ClassMetrics.NUM_DEPENDENCIES, scopeOf(kotlin), kotlin);
        assertEquals(values.toString(), 2.0, values.get("q.K"));
        assertNull(values.get("p.A"));
    }

    public void testAHalfWrittenClassThrowsNothing() {
        myFixture.addFileToProject("p/A.java", MIXED_JAVA);
        final PsiFile file = myFixture.addFileToProject("q/K.kt",
                MIXED_KOTLIN + "class Broken { fun m() { missing(; K(\n");
        final Map<String, Double> values = calculate(ClassMetrics.NUM_DEPENDENCIES, List.of(file));
        assertEquals(values.toString(), 1.0, values.get("q.Impl"));
    }

    public void testTheCollectorStopsWhenTheRunIsCancelled() {
        final StringBuilder code = new StringBuilder("package p\nfun top() {}\nclass Calls { fun m() {\n");
        for (int i = 0; i < 2_000; i++) {
            code.append("top()\n");
        }
        final KtFile file = (KtFile) myFixture.addFileToProject("p/Calls.kt", code.append("} }\n").toString());
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final AtomicInteger uses = new AtomicInteger();
        final DependencyMap map = new DependencyMap() {
            @Override
            public void addNamedClass(@NotNull PsiClass aClass) {
                indicator.cancel();
                super.addNamedClass(aClass);
            }

            @Override
            public void addUse(@NotNull PsiClass dependent, @NotNull PsiClass used, @NotNull PsiElement place) {
                uses.incrementAndGet();
                super.addUse(dependent, used, place);
            }
        };

        try {
            ProgressManager.getInstance().runProcess(() -> KotlinDependencyCollector.collect(file, map), indicator);
            fail("The collector must stop when the run is cancelled");
        } catch (ProcessCanceledException expected) {
            assertEquals(0, uses.get());
        }
    }

    public void testAScriptAndAFileOutsideTheSourceRootsAddNoClasses() {
        final KtFile script = (KtFile) myFixture.addFileToProject("p/S.kts", "class InScript { val d: p.D? = null }\n");
        myFixture.addFileToProject("p/D.kt", "package p\nclass D\n");
        underResourceRoot("p/Outside.kt", "package p\nclass Outside { val d: D? = null }\n", outside -> {
            final DependencyMap map = new SimpleRunContext(getProject(), new AnalysisScope(
                    getProject())).get(DependencyMap.INPUT);
            final List<PsiClass> classes = new ArrayList<>(List.of(script.getClasses()));
            classes.addAll(List.of(((KtFile) outside).getClasses()));
            assertFalse(classes.isEmpty());
            for (final PsiClass aClass : classes) {
                assertFalse(aClass.getQualifiedName(), map.isAnalysed(aClass));
                assertTrue(aClass.getQualifiedName(), map.calculateDependencies(aClass).isEmpty());
            }
            final PsiClass d = ((KtFile) myFixture.getPsiManager().findFile(
                    myFixture.findFileInTempDir("p/D.kt"))).getClasses()[0];
            assertTrue(map.isAnalysed(d));
            assertTrue(map.calculateDependents(d).isEmpty());
        });
    }
}
