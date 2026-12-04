package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.idea.base.platforms.KotlinPlatformUtils;
import org.jetbrains.kotlin.platform.js.JsPlatforms;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The structure of the Kotlin classes (`class.constructors`, `class.inner-classes`) and the counts of classes,
/// interfaces, methods and lambdas of the package, module and project (`package.classes`, `abstract-classes`,
/// `concrete-classes`, `enum-classes`, `annotation-interfaces`, `interfaces`, `top-level-classes`,
/// `top-level-interfaces`, `product-classes`, `anonymous-classes`, `lambdas`, `methods`), twins of the Java ones:
/// `ClassCountCalculator` counts every class (`object` expressions and local classes included, enum constant bodies
/// not) and `MethodCountCalculator` every method, those of anonymous and local classes included.
public class KotlinClassStructureTest extends MetricTestCase {

    private int files;

    // the code goes in a file K.kt of package p, in a directory of its own for each call
    private PsiFile kotlin(String code) {
        return myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
    }

    private double count(Metric metric, String code) {
        final Map<String, Double> values = calculate(metric, List.of(kotlin(code)));
        assertEquals(values.toString(), 1, values.size());
        return values.values().iterator().next();
    }

    // ---- the cases of the plan, over the file of the rows ----

    private PsiFile rowsFile() {
        return myFixture.addFileToProject("p/K.kt", KotlinRowsTest.SOURCE);
    }

    public void testConstructorsOfTheClasses() {
        // the primary one written in the header plus the secondary ones
        assertEquals(Map.of("p.C", 2.0, "p.C.Companion", 0.0, "p.C.Nested", 0.0, "p.C.Single", 0.0, "p.E", 0.0,
                        "p.O", 0.0),
                calculate(ClassMetrics.NUM_CONSTRUCTORS, List.of(rowsFile())));
    }

    public void testInnerClassesAreTheOnesDeclaredInTheBody() {
        // C holds the companion, Nested and Single; the entries of an enum are not classes of it
        assertEquals(Map.of("p.C", 3.0, "p.C.Companion", 0.0, "p.C.Nested", 0.0, "p.C.Single", 0.0, "p.E", 0.0,
                        "p.O", 0.0),
                calculate(ClassMetrics.NUM_INNER_CLASSES, List.of(rowsFile())));
    }

    public void testTheCountsOfThePackage() {
        final List<PsiFile> file = List.of(rowsFile());
        assertEquals(9.0, calculate(PackageMetrics.NUM_CLASSES, file).get("p"));
        assertEquals(2.0, calculate(PackageMetrics.NUM_INTERFACES, file).get("p"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_ANNOTATION_CLASSES, file).get("p"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_ENUM_CLASSES, file).get("p"));
        assertEquals(0.0, calculate(PackageMetrics.NUM_ABSTRACT_CLASSES, file).get("p"));
        // C, Companion, Nested, Single, O and the object expression
        assertEquals(6.0, calculate(PackageMetrics.NUM_CONCRETE_CLASSES, file).get("p"));
        assertEquals(3.0, calculate(PackageMetrics.NUM_TOP_LEVEL_CLASSES, file).get("p"));
        // I and Ann, an annotation class being an interface as an @interface is
        assertEquals(2.0, calculate(PackageMetrics.NUM_TOP_LEVEL_INTERFACES, file).get("p"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_ANONYMOUS_CLASSES, file).get("p"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_LAMBDAS, file).get("p"));
        // the ten rows (the <init> of C among them): run() of the object expression is part of m()
        assertEquals(10.0, calculate(PackageMetrics.NUM_METHODS, file).get("p"));
        assertEquals(9.0, calculate(PackageMetrics.NUM_PRODUCT_CLASSES, file).get("p"));
    }

    public void testTheRecursiveVariantsAndTheModuleAndTheProject() {
        final List<PsiFile> file = List.of(myFixture.addFileToProject("a/b/K.kt", "package a.b\nclass C { fun m() {} }"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_CLASSES_RECURSIVE, file).get("a.b"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_CLASSES_RECURSIVE, file).get("a"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_METHODS_RECURSIVE, file).get("a"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_CONCRETE_CLASSES_RECURSIVE, file).get("a"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_TOP_LEVEL_CLASSES_RECURSIVE, file).get("a"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_PRODUCT_CLASSES_RECURSIVE, file).get("a"));
        final String module = getModule().getName();
        assertEquals(1.0, calculate(ModuleMetrics.NUM_CLASSES, file).get(module));
        assertEquals(1.0, calculate(ModuleMetrics.NUM_METHODS, file).get(module));
        assertEquals(1.0, calculate(ModuleMetrics.NUM_CONCRETE_CLASSES, file).get(module));
        assertEquals(1.0, calculate(ModuleMetrics.NUM_PRODUCT_CLASSES, file).get(module));
        assertEquals(1.0, calculate(ProjectMetrics.NUM_CLASSES, file).get("project"));
        assertEquals(1.0, calculate(ProjectMetrics.NUM_METHODS, file).get("project"));
        assertEquals(1.0, calculate(ProjectMetrics.NUM_TOP_LEVEL_CLASSES, file).get("project"));
        assertEquals(0.0, calculate(ProjectMetrics.NUM_TOP_LEVEL_INTERFACES, file).get("project"));
    }

    public void testASealedClassIsAbstract() {
        assertEquals(1.0, count(PackageMetrics.NUM_ABSTRACT_CLASSES, "sealed class S"));
        assertEquals(0.0, count(PackageMetrics.NUM_CONCRETE_CLASSES, "sealed class S"));
        assertEquals(1.0, count(PackageMetrics.NUM_ABSTRACT_CLASSES, "abstract class S"));
    }

    public void testAnInterfaceIsNeitherAbstractNorConcrete() {
        assertEquals(0.0, count(PackageMetrics.NUM_ABSTRACT_CLASSES, "sealed interface S"));
        assertEquals(0.0, count(PackageMetrics.NUM_CONCRETE_CLASSES, "fun interface S { fun f() }"));
        assertEquals(1.0, count(PackageMetrics.NUM_INTERFACES, "fun interface S { fun f() }"));
    }

    public void testObjectsAndDataAndValueClassesAreConcrete() {
        assertEquals(4.0, count(PackageMetrics.NUM_CONCRETE_CLASSES,
                "object O\ndata class D(val a: Int)\n@JvmInline value class V(val a: Int)\nopen class P"));
    }

    public void testAnEnumIsNeitherAbstractNorConcrete() {
        assertEquals(0.0, count(PackageMetrics.NUM_ABSTRACT_CLASSES, "enum class E { A { }; abstract fun w(): Int }"));
        assertEquals(0.0, count(PackageMetrics.NUM_CONCRETE_CLASSES, "enum class E { A, B }"));
        assertEquals(1.0, count(PackageMetrics.NUM_ENUM_CLASSES, "enum class E { A, B }"));
    }

    public void testAnAnnotationClassIsAnAnnotationAndAnInterfaceButNotConcrete() {
        assertEquals(1.0, count(PackageMetrics.NUM_ANNOTATION_CLASSES, "annotation class Ann"));
        assertEquals(1.0, count(PackageMetrics.NUM_INTERFACES, "annotation class Ann"));
        assertEquals(0.0, count(PackageMetrics.NUM_CONCRETE_CLASSES, "annotation class Ann"));
        assertEquals(1.0, count(PackageMetrics.NUM_TOP_LEVEL_INTERFACES, "annotation class Ann"));
        assertEquals(0.0, count(PackageMetrics.NUM_TOP_LEVEL_CLASSES, "annotation class Ann"));
        assertEquals(1.0, count(PackageMetrics.NUM_CLASSES, "annotation class Ann"));
    }

    // ---- constructors and inner classes ----

    public void testConstructorsAreThePrimaryOneWrittenAndTheSecondaryOnes() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_CONSTRUCTORS, List.of(kotlin("""
                class A
                class B()
                class C(val x: Int) { constructor() : this(0); constructor(s: String) : this(s.length) }
                class P private constructor()
                class D { constructor(a: Int) }
                enum class E(val v: Int) { X(1), Y(2) }
                data class F(val a: Int)
                object O
                """)));
        assertEquals(Map.of("p.A", 0.0, "p.B", 1.0, "p.C", 3.0, "p.P", 1.0, "p.D", 1.0, "p.E", 1.0, "p.F", 1.0,
                "p.O", 0.0), values);
    }

    public void testInterfacesAndAnnotationsHaveNoConstructorCount() {
        assertEquals(Map.of(), calculate(ClassMetrics.NUM_CONSTRUCTORS, List.of(kotlin("interface I\nannotation class A"))));
        assertEquals(Map.of(), calculate(ClassMetrics.NUM_INNER_CLASSES, List.of(kotlin("interface I"))));
    }

    public void testInnerClassesAreNotTheLocalOnesNorTheDeeperOnes() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_INNER_CLASSES, List.of(kotlin("""
                class A {
                    class B { class Deep }
                    interface I
                    object O
                    companion object
                    annotation class An
                    enum class E { X, Y }
                    fun f() { class Local; object : Any() { } }
                }
                """)));
        // B, I, O, the companion, An and E; Deep belongs to B; the local class and the object expression to nobody
        assertEquals(6.0, values.get("p.A"));
        assertEquals(1.0, values.get("p.A.B"));
        assertEquals(0.0, values.get("p.A.B.Deep"));
    }

    // ---- twins of the Java counts ----

    private static final String JAVA = """
            package p;
            public class A {
                Object o = new Object() { public String toString() { return ""; } };
                A() { }
                void f() { class L { void g() {} } Runnable r = () -> {}; }
                enum E { X { void h() {} }, Y; void e() {} }
                interface I { void i(); }
                @interface An {}
                abstract static class B { abstract void b(); }
            }
            """;

    private static final String KOTLIN = """
            package p
            class A {
                val o = object { override fun toString() = "" }
                fun f() { class L { fun g() {} }; val r = { } }
                enum class E { X { fun h() {} }, Y; fun e() {} }
                interface I { fun i() }
                annotation class An
                abstract class B { abstract fun b() }
            }
            """;

    private Map<String, Double> values(List<? extends Metric> metrics, PsiFile file, String key) {
        final Map<String, Double> values = new LinkedHashMap<>();
        for (final Metric metric : metrics) {
            values.put(metric.getId().replaceFirst("^[a-z-]+\\.", ""),
                    calculate(metric, List.of(file)).get(key));
        }
        return values;
    }

    public void testTheCountsAreThoseOfTheEquivalentJava() {
        final PsiFile java = myFixture.addFileToProject("p/A.java", JAVA);
        final PsiFile kotlin = myFixture.addFileToProject("p/K.kt", KOTLIN);
        final List<Metric> packageMetrics = List.of(PackageMetrics.NUM_CLASSES, PackageMetrics.NUM_ABSTRACT_CLASSES,
                PackageMetrics.NUM_CONCRETE_CLASSES, PackageMetrics.NUM_ENUM_CLASSES,
                PackageMetrics.NUM_ANNOTATION_CLASSES, PackageMetrics.NUM_INTERFACES,
                PackageMetrics.NUM_TOP_LEVEL_CLASSES, PackageMetrics.NUM_TOP_LEVEL_INTERFACES,
                PackageMetrics.NUM_PRODUCT_CLASSES, PackageMetrics.NUM_ANONYMOUS_CLASSES, PackageMetrics.NUM_LAMBDAS,
                PackageMetrics.NUM_METHODS, PackageMetrics.NUM_CLASSES_RECURSIVE,
                PackageMetrics.NUM_METHODS_RECURSIVE);
        final Map<String, Double> expected = values(packageMetrics, java, "p");
        // hand computed: A, the object expression, L, E, I, An and B; the constructor (the <init> of Kotlin), f, toString,
        // h, e, i and b (g is part of f)
        assertEquals(7.0, expected.get("classes"));
        assertEquals(1.0, expected.get("abstract-classes"));
        assertEquals(3.0, expected.get("concrete-classes"));
        assertEquals(1.0, expected.get("enum-classes"));
        assertEquals(1.0, expected.get("annotation-interfaces"));
        assertEquals(2.0, expected.get("interfaces"));
        assertEquals(1.0, expected.get("top-level-classes"));
        assertEquals(0.0, expected.get("top-level-interfaces"));
        assertEquals(7.0, expected.get("product-classes"));
        assertEquals(1.0, expected.get("anonymous-classes"));
        assertEquals(1.0, expected.get("lambdas"));
        assertEquals(7.0, expected.get("methods"));
        assertEquals(expected, values(packageMetrics, kotlin, "p"));

        final String module = getModule().getName();
        final List<Metric> moduleMetrics = List.of(ModuleMetrics.NUM_CLASSES, ModuleMetrics.NUM_ABSTRACT_CLASSES,
                ModuleMetrics.NUM_CONCRETE_CLASSES, ModuleMetrics.NUM_ENUM_CLASSES,
                ModuleMetrics.NUM_ANNOTATION_CLASSES, ModuleMetrics.NUM_INTERFACES,
                ModuleMetrics.NUM_TOP_LEVEL_CLASSES, ModuleMetrics.NUM_TOP_LEVEL_INTERFACES,
                ModuleMetrics.NUM_PRODUCT_CLASSES, ModuleMetrics.NUM_METHODS);
        assertEquals(values(moduleMetrics, java, module), values(moduleMetrics, kotlin, module));
        final List<Metric> projectMetrics = List.of(ProjectMetrics.NUM_CLASSES, ProjectMetrics.NUM_ABSTRACT_CLASSES,
                ProjectMetrics.NUM_CONCRETE_CLASSES, ProjectMetrics.NUM_ENUM_CLASSES,
                ProjectMetrics.NUM_ANNOTATION_CLASSES, ProjectMetrics.NUM_INTERFACES,
                ProjectMetrics.NUM_TOP_LEVEL_CLASSES, ProjectMetrics.NUM_TOP_LEVEL_INTERFACES,
                ProjectMetrics.NUM_PRODUCT_CLASSES, ProjectMetrics.NUM_METHODS);
        assertEquals(values(projectMetrics, java, "project"), values(projectMetrics, kotlin, "project"));
        assertEquals(7.0, values(projectMetrics, kotlin, "project").get("classes"));
    }

    public void testTheConstructorsAndInnerClassesAreThoseOfTheEquivalentJava() {
        final PsiFile java = myFixture.addFileToProject("p/A.java", """
                package p;
                public class A {
                    A() {} A(int a) {}
                    static class B {} interface I {} enum E { X } @interface An {} static class C {}
                    void f() { class Local {} }
                }
                """);
        final PsiFile kotlin = myFixture.addFileToProject("p/K.kt", """
                package p
                class A {
                    constructor(); constructor(a: Int)
                    class B; interface I; enum class E { X }; annotation class An; class C
                    fun f() { class Local }
                }
                """);
        for (final Metric metric : List.of(ClassMetrics.NUM_CONSTRUCTORS, ClassMetrics.NUM_INNER_CLASSES)) {
            assertEquals(metric.getId(), 2.0 + (metric == ClassMetrics.NUM_INNER_CLASSES ? 3.0 : 0.0),
                    calculate(metric, List.of(java)).get("p.A"));
            assertEquals(metric.getId(), calculate(metric, List.of(java)).get("p.A"),
                    calculate(metric, List.of(kotlin)).get("p.A"));
        }
    }

    // ---- what counts ----

    public void testLocalClassesAndObjectExpressionsCountButAreNotTopLevel() {
        final String code = "fun f() { class L { fun g() {} }; val o = object : Runnable { override fun run() {} } }";
        assertEquals(2.0, count(PackageMetrics.NUM_CLASSES, code));
        assertEquals(0.0, count(PackageMetrics.NUM_TOP_LEVEL_CLASSES, code));
        assertEquals(1.0, count(PackageMetrics.NUM_ANONYMOUS_CLASSES, code));
        assertEquals(2.0, count(PackageMetrics.NUM_CONCRETE_CLASSES, code));
        // f: the member functions of the local class and of the object expression are part of it, as in Java
        assertEquals(1.0, count(PackageMetrics.NUM_METHODS, code));
    }

    public void testObjectExpressionsInPropertiesAndInitializersCount() {
        assertEquals(3.0, count(PackageMetrics.NUM_ANONYMOUS_CLASSES, """
                val a = object { }
                class C { val b = object { }; init { object : Any() { } } }
                """));
    }

    public void testFunctionsDeclaredInsideFunctionsAreNotMethods() {
        assertEquals(1.0, count(PackageMetrics.NUM_METHODS, "fun f() { fun local() {}; val a = fun() {} }"));
    }

    public void testAccessorsAndSecondaryConstructorsAreMethodsAndGeneratedOnesAreNot() {
        // twice.get(), the constructor and <init> (the primary constructor, with the initializer of plain); the
        // default accessors are not
        assertEquals(3.0, count(PackageMetrics.NUM_METHODS,
                "class C(val x: Int) { val twice: Int get() = x * 2; var plain = 1; constructor() : this(0) }"));
    }

    public void testAbstractAndExternalFunctionsAreMethodsAsInJava() {
        assertEquals(3.0, count(PackageMetrics.NUM_METHODS,
                "abstract class A { abstract fun a(); external fun n(): Int }\ninterface I { fun i() }"));
    }

    public void testEnumEntryBodiesAreNotClassesButTheirFunctionsAreMethods() {
        final String code = "enum class E { A { fun f() = 1 }, B; fun g() = 2 }";
        assertEquals(1.0, count(PackageMetrics.NUM_CLASSES, code));
        assertEquals(2.0, count(PackageMetrics.NUM_METHODS, code));
        assertEquals(0.0, count(PackageMetrics.NUM_ANONYMOUS_CLASSES, code));
    }

    public void testAClassInTheBodyOfAnEnumEntryCountsAsInJava() {
        assertEquals(2.0, count(PackageMetrics.NUM_CLASSES, "enum class E { A { class N { fun n() {} } } }"));
        assertEquals(1.0, count(PackageMetrics.NUM_METHODS, "enum class E { A { class N { fun n() {} } } }"));
    }

    public void testLambdasAndAnonymousFunctionsAreCountedWhereverTheyAre() {
        assertEquals(5.0, count(PackageMetrics.NUM_LAMBDAS, """
                val top = { 1 }
                fun f(l: List<Int>) { l.forEach { it.let { } }; val a = fun(x: Int) {}; val r = ::f }
                class C { val p = { } }
                """));
    }

    public void testAFileWithoutLambdasHasARowWithZero() {
        assertEquals(0.0, count(PackageMetrics.NUM_LAMBDAS, "fun f() {}"));
    }

    public void testAFileWithOnlyFunctionsGivesNoClassRowButAMethodRow() {
        final PsiFile file = kotlin("fun f() {}");
        assertEquals(Map.of(), calculate(PackageMetrics.NUM_CLASSES, List.of(file)));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.NUM_METHODS, List.of(file)));
        assertEquals(Map.of("p", 0.0), calculate(PackageMetrics.NUM_LAMBDAS, List.of(file)));
    }

    public void testAHalfWrittenFileDoesNotThrow() {
        final PsiFile broken = myFixture.addFileToProject("p/B.kt",
                "package p\nclass D { fun a() = 1 }\nfun b() { when (x) { } }\nfun broken(");
        assertEquals(1.0, calculate(PackageMetrics.NUM_CLASSES, List.of(broken)).get("p"));
        assertTrue(calculate(PackageMetrics.NUM_METHODS, List.of(broken)).get("p") >= 2.0);
    }

    public void testANamelessClassHasNoRowButCountsInTheCounts() {
        // `class {` is half-written code: no row, but, as in Java, every class and its functions are counted
        final String code = "class D { fun a() = 1 }\nclass { fun x() = 2 }";
        assertEquals(2.0, count(PackageMetrics.NUM_CLASSES, code));
        assertEquals(2.0, count(PackageMetrics.NUM_TOP_LEVEL_CLASSES, code));
        assertEquals(2.0, count(PackageMetrics.NUM_CONCRETE_CLASSES, code));
        assertEquals(2.0, count(PackageMetrics.NUM_METHODS, code));
        assertEquals(Map.of("p.D", 0.0), calculate(ClassMetrics.NUM_CONSTRUCTORS, List.of(kotlin(code))));
    }

    public void testScriptsAndOtherPlatformsAddNothing() {
        final PsiFile script = myFixture.addFileToProject("build.gradle.kts", "class S\nfun f() {}\nval l = { }\n");
        final PsiFile js = myFixture.addFileToProject("p/J.kt", "package p\nclass J { fun j() {} }\nval l = { }\n");
        KotlinPlatformUtils.setForcedTargetPlatform((KtFile) js, JsPlatforms.INSTANCE.getDefaultJsPlatform());
        final PsiFile java = myFixture.addFileToProject("p/A.java", "package p; class A { void m() {} }");
        final List<PsiFile> all = new ArrayList<>(List.of(script, js, java));
        assertEquals(1.0, calculate(PackageMetrics.NUM_CLASSES, all).get("p"));
        assertEquals(1.0, calculate(PackageMetrics.NUM_METHODS, all).get("p"));
        assertEquals(0.0, calculate(PackageMetrics.NUM_LAMBDAS, all).get("p"));
    }

    public void testAMixedPackageHasOneRowWithTheSum() {
        final List<PsiFile> all = List.of(
                myFixture.addFileToProject("p/A.java", "package p; class A { void m() { Runnable r = () -> {}; } }"),
                myFixture.addFileToProject("p/K.kt", "package p\nclass C { fun f() { val l = { } } }"));
        assertEquals(2.0, calculate(PackageMetrics.NUM_CLASSES, all).get("p"));
        assertEquals(2.0, calculate(PackageMetrics.NUM_METHODS, all).get("p"));
        assertEquals(2.0, calculate(PackageMetrics.NUM_LAMBDAS, all).get("p"));
        assertEquals(2.0, calculate(ProjectMetrics.NUM_CLASSES, all).get("project"));
    }

    // ---- production and test code ----

    public void testKotlinUnderATestRootIsNotProduction() {
        underTestRoot(() -> {
            final List<PsiFile> all = List.of(
                    myFixture.addFileToProject("p/K.kt", "package p\nclass K"),
                    myFixture.addFileToProject("tests/p/KTest.kt", "package p\nclass KTest { class Inner }"));
            assertEquals(3.0, calculate(PackageMetrics.NUM_CLASSES, all).get("p"));
            assertEquals(1.0, calculate(PackageMetrics.NUM_PRODUCT_CLASSES, all).get("p"));
            assertEquals(1.0, calculate(PackageMetrics.NUM_PRODUCT_CLASSES_RECURSIVE, all).get("p"));
            assertEquals(1.0, calculate(ModuleMetrics.NUM_PRODUCT_CLASSES, all).get(getModule().getName()));
            assertEquals(1.0, calculate(ProjectMetrics.NUM_PRODUCT_CLASSES, all).get("project"));
        });
    }

    public void testAPackageOfOnlyKotlinTestsHasARowWithZeroProductClasses() {
        underTestRoot(() -> {
            final List<PsiFile> all = List.of(myFixture.addFileToProject("tests/t/KTest.kt", "package t\nclass KTest"));
            assertEquals(Map.of("t", 0.0), calculate(PackageMetrics.NUM_PRODUCT_CLASSES, all));
        });
    }
}
