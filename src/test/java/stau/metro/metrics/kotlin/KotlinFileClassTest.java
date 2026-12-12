package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The file class row of a Kotlin file: the class that Java sees for its top-level functions and properties
/// (`p.UtilsKt`), with the class metrics that apply to it ([KotlinRows#hasFileClassRow]).
public class KotlinFileClassTest extends MetricTestCase {

    private static final String UTILS = """
            package p

            fun one(): A = A()

            fun two(a: A?): Int = if (a == null) 1 else 2

            fun three(): B {
                one()
                return B()
            }
            """;

    private List<PsiFile> files;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        files = List.of(
                myFixture.addFileToProject("p/A.kt", "package p\n\nclass A\n"),
                myFixture.addFileToProject("p/B.kt", "package p\n\nclass B\n"),
                myFixture.addFileToProject("p/Utils.kt", UTILS));
    }

    @Override
    protected void tearDown() throws Exception {
        files = null;
        super.tearDown();
    }

    private Double value(Metric metric, String key, List<PsiFile> measured) {
        return calculate(metric, measured).get(key);
    }

    private Double utils(Metric metric) {
        return value(metric, "p.UtilsKt", files);
    }

    private List<PsiFile> withFile(String path, String text) {
        return List.of(myFixture.addFileToProject(path, text));
    }

    // The check of the issue: three functions that use two classes of the project
    public void testThreeFunctionsThatUseTwoClassesAreThreeMethodsCoupledToTwoClasses() {
        assertEquals(3.0, utils(ClassMetrics.CLASS_SIZE_OPERATIONS));
        assertEquals(3.0, utils(ClassMetrics.NUM_OPERATIONS_ADDED));
        assertEquals(2.0, utils(ClassMetrics.COUPLING_BETWEEN_OBJECTS));
        assertEquals(2.0, utils(ClassMetrics.NUM_DEPENDENCIES));
        assertEquals(0.0, utils(ClassMetrics.NUM_DEPENDENTS));
    }

    public void testTheComplexityIsThatOfItsFunctions() {
        assertEquals(4.0, utils(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY));
        assertEquals(4.0 / 3.0, utils(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY), 1e-9);
        assertEquals(2.0, utils(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY));
    }

    // Its three functions, and the constructors of A and B (written by nobody: the classes); one() is already there
    public void testTheResponseIsItsFunctionsAndWhatTheyCall() {
        assertEquals(5.0, utils(ClassMetrics.RESPONSE_FOR_CLASS));
    }

    public void testTheLinesAreThoseOfItsFunctionsAndProperties() {
        assertEquals(6.0, utils(ClassMetrics.LINES_OF_CODE));
        final List<PsiFile> commented = withFile("q/C.kt", """
                package q

                /** The answer. */
                val answer = 42

                class C {
                    fun inClass() {}
                }

                // alone
                fun f() {
                    // inside
                }
                """);
        // the KDoc and the comment before a declaration are part of it, as for a member of a class
        assertEquals(6.0, value(ClassMetrics.LINES_OF_CODE, "q.CKt", commented));
        assertEquals(3.0, value(ClassMetrics.SOURCE_LINES_OF_CODE, "q.CKt", commented));
        assertEquals(3.0, value(ClassMetrics.LINES_OF_CODE, "q.C", commented));
    }

    public void testTheMetricsThatDoNotApplyLeaveTheRowEmpty() {
        for (final Metric metric : List.of(ClassMetrics.DEPTH_OF_INHERITANCE, ClassMetrics.NUM_CHILDREN,
                ClassMetrics.NUM_SUBCLASSES, ClassMetrics.NUM_INTERFACES_IMPLEMENTED,
                ClassMetrics.NUM_OPERATIONS_INHERITED, ClassMetrics.NUM_OPERATIONS_OVERRIDDEN,
                ClassMetrics.NUM_ATTRIBUTES_INHERITED, ClassMetrics.LACK_OF_COHESION_OF_METHODS,
                ClassMetrics.NUM_CONSTRUCTORS, ClassMetrics.WEIGHT_OF_CLASS, ClassMetrics.HALSTEAD_LENGTH,
                ClassMetrics.COMMENT_LINES_OF_CODE, ClassMetrics.NUM_STATEMENTS)) {
            final Map<String, Double> values = calculate(metric, files);
            assertFalse(metric.getId() + ": " + values, values.containsKey("p.UtilsKt"));
        }
    }

    public void testAFileWithoutTopLevelFunctionsOrPropertiesHasNoRow() {
        final List<PsiFile> classes = withFile("q/Only.kt", "package q\n\nclass Only { fun f() {} }\n"
                + "typealias Other = Only\n");
        for (final Metric metric : List.of(ClassMetrics.LINES_OF_CODE, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY,
                ClassMetrics.COUPLING_BETWEEN_OBJECTS)) {
            assertEquals(metric.getId(), List.of("q.Only"), List.copyOf(calculate(metric, classes).keySet()));
        }
    }

    public void testATopLevelPropertyIsEnough() {
        final List<PsiFile> property = withFile("q/Constants.kt", "package q\n\nconst val ANSWER = 42\n");
        assertEquals(1.0, value(ClassMetrics.LINES_OF_CODE, "q.ConstantsKt", property));
        assertEquals(0.0, value(ClassMetrics.CLASS_SIZE_OPERATIONS, "q.ConstantsKt", property));
        assertEquals(0.0, value(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "q.ConstantsKt", property));
        // no method with a body: no average
        assertNull(value(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, "q.ConstantsKt", property));
    }

    // The accessors with a body are operations; the members of an object expression of a property initializer are
    // methods of the file class, as those of the initialization of a class are of the class, but not operations
    public void testAccessorsAndObjectExpressionsOfTheProperties() {
        final List<PsiFile> properties = withFile("q/Props.kt", """
                package q

                var flag = false
                val shown: String get() = if (flag) "on" else "off"
                val listener = object {
                    fun changed(x: Int) = if (x > 0) 1 else 0
                }
                """);
        assertEquals(1.0, value(ClassMetrics.CLASS_SIZE_OPERATIONS, "q.PropsKt", properties));
        assertEquals(4.0, value(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "q.PropsKt", properties));
        assertEquals(2.0, value(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, "q.PropsKt", properties));
    }

    // The initializers and delegates of the top-level properties count in no row, while those of the properties of
    // a class make its <init> row: the file class has no initialization row. Only pick() is a method of the file
    // class, which has its complexity; the same three properties give Holder.<init>() 1 + 3. Counting them, in a row
    // of the static initialization of the file class for example, would be a feature of its own
    public void testTheInitializersOfTopLevelPropertiesCountInNoRow() {
        final List<PsiFile> properties = withFile("q/Init.kt", """
                package q

                fun pick(): Boolean = true
                val chosen = if (pick()) 1 else 2
                val lazily by lazy { if (pick()) 1 else 2 }
                val sign = when { pick() -> 1; else -> -1 }

                class Holder {
                    val chosen = if (pick()) 1 else 2
                    val lazily by lazy { if (pick()) 1 else 2 }
                    val sign = when { pick() -> 1; else -> -1 }
                }
                """);
        assertEquals(Map.of("q.InitKt.pick()", 1.0, "q.Holder.<init>()", 4.0),
                calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, properties));
        assertEquals(1.0, value(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "q.InitKt", properties));
        assertEquals(4.0, value(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "q.Holder", properties));
    }

    // What the classes of the file do is theirs
    public void testTheClassesOfTheFileAreNotPartOfIt() {
        final List<PsiFile> mixed = withFile("q/Mixed.kt", """
                package q

                fun top() = 1

                class Mixed {
                    fun m(x: Int) = if (x > 0) top() else Other().hashCode()
                }

                class Other
                """);
        assertEquals(1.0, value(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "q.MixedKt", mixed));
        assertEquals(1.0, value(ClassMetrics.RESPONSE_FOR_CLASS, "q.MixedKt", mixed));
        assertEquals(0.0, value(ClassMetrics.NUM_DEPENDENCIES, "q.MixedKt", mixed));
        assertEquals(1.0, value(ClassMetrics.NUM_DEPENDENTS, "q.MixedKt", mixed));
    }

    public void testJvmNameNamesTheRowAndNotTheMethods() {
        final List<PsiFile> named = withFile("q/Strings.kt", """
                @file:JvmName("StringUtils")
                package q

                fun shout(s: String) = s + "!"
                """);
        assertEquals(1.0, value(ClassMetrics.CLASS_SIZE_OPERATIONS, "q.StringUtils", named));
        assertNull(value(ClassMetrics.CLASS_SIZE_OPERATIONS, "q.StringsKt", named));
        assertEquals(List.of("q.StringsKt.shout(String)"),
                List.copyOf(calculate(MethodMetrics.LINES_OF_CODE, named).keySet()));
    }

    // The key, read from the file, is the name of the class that Java sees
    public void testTheKeyIsTheNameOfTheClassThatJavaSees() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final Map<String, String> files = Map.of(
                "q/my-utils.kt", "package q\nfun f() {}\n",
                "NoPackage.kt", "fun g() {}\n",
                "q/Named.kt", "@file:JvmName(\"Other\")\npackage q\nval x = 1\n",
                "q/Part.kt", "@file:JvmName(\"Whole\")\n@file:JvmMultifileClass\npackage q\nfun h() {}\n");
        final Map<String, String> expected = Map.of("q/my-utils.kt", "q.My_utilsKt", "NoPackage.kt", "NoPackageKt",
                "q/Named.kt", "q.Other", "q/Part.kt", "q.Whole");
        for (final Map.Entry<String, String> file : files.entrySet()) {
            final KtFile kotlin = (KtFile) myFixture.addFileToProject(file.getKey(), file.getValue());
            assertEquals(expected.get(file.getKey()), KotlinKeys.ofFileClass(kotlin));
            assertEquals(KotlinGraph.nodes(kotlin).get(kotlin).getQualifiedName(), KotlinKeys.ofFileClass(kotlin));
        }
    }

    public void testAFileClassAndAClassCanFormACycle() {
        final List<PsiFile> cycle = withFile("q/Cycle.kt", """
                package q

                fun make() = Maker()

                class Maker { fun again() = make() }
                """);
        assertEquals(1.0, value(ClassMetrics.NUM_CYCLIC_DEPENDENCIES, "q.CycleKt", cycle));
        assertEquals(1.0, value(ClassMetrics.NUM_CYCLIC_DEPENDENCIES, "q.Maker", cycle));
    }

    // The functions already counted in the package, the module and the project; the file class is no class of them
    public void testThePackageModuleAndProjectTotalsAreThoseOfTheFunctions() {
        final String module = getModule().getName();
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.NUM_METHODS, files));
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.NUM_CLASSES, files));
        assertEquals(Map.of("p", 4.0), calculate(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files));
        assertEquals(Map.of("p", 11.0), calculate(PackageMetrics.LINES_OF_CODE, files));
        assertEquals(Map.of(module, 3.0), calculate(ModuleMetrics.NUM_METHODS, files));
        assertEquals(Map.of(module, 2.0), calculate(ModuleMetrics.NUM_CLASSES, files));
        assertEquals(Map.of(module, 4.0), calculate(ModuleMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files));
        assertEquals(3.0, calculate(ProjectMetrics.NUM_METHODS, files).get("project"));
        assertEquals(2.0, calculate(ProjectMetrics.NUM_CLASSES, files).get("project"));
        // the class rows: A, B and the file class, which the class count of the package leaves out
        assertEquals(List.of("p.A", "p.B", "p.UtilsKt"),
                calculate(ClassMetrics.LINES_OF_CODE, files).keySet().stream().sorted().toList());
    }
}
