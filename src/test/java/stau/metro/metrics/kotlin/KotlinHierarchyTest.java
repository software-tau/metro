package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.CodeInsightTestFixture;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The hierarchy metrics (`class.dit`, `class.noc`, `class.subclasses`, `class.interfaces-implemented`,
/// `interface.implementations` and `interface.subinterfaces`) of the Kotlin classes: the Java computation applied to
/// the class that Java sees, over one hierarchy shared by both languages ("La jerarquía entre los dos lenguajes").
public class KotlinHierarchyTest extends MetricTestCase {

    static final String H = """
            package h
            interface Shape { fun area(): Double; fun describe() = "s"; val sides: Int; val label: String get() = "l"; var tag: String }
            interface Named { val name: String }
            open class Base(val id: Int, protected var secret: Int, plain: Int) : JRoot(), Named {
                open fun work() {}
                fun keep() {}
                protected open fun hook() {}
                private fun hidden() {}
                internal fun inside() {}
                var state = 0
                private val priv = 1
                val computed: Int get() = id * 2
                var custom: Int = 0
                    get() = field + 1
                    set(v) { field = v }
                var onlySet: Int = 0
                    private set
                lateinit var late: String
                val lazyOne by lazy { 1 }
                open val overridable: Int = 1
                open val openComputed: Int get() = 1
                protected open val guarded: Int = 5
                override val name: String get() = "b"
                override fun toString() = "Base"
                constructor() : this(0, 0, 0)
                fun String.ext(): Int = length
                val String.extProp: Int get() = length
                companion object { const val C = 1; @JvmStatic fun make() = Base(); fun plain() {}; val inst = 2 }
            }
            abstract class Mid : Base(), Shape {
                abstract val pending: Int
                abstract fun todo()
                override fun work() {}
                override fun hook() {}
                override val overridable = 2
                override val openComputed: Int get() = 3
                override val guarded = 6
                override val sides = 4
                override var tag = "t"
            }
            data class Leaf(val title: String, var count: Int = 0) : Mid() {
                override fun area() = 1.0
                override val pending = 0
                override fun todo() {}
                override fun describe() = "leaf"
            }
            enum class E(val code: Int) { A(1), B(2) { override fun f() {} }; open fun f() {} }
            object Single : Shape { override fun area() = 0.0; override val sides = 0; override var tag = ""; val x = 1; const val K = 2 }
            @JvmInline value class V(val raw: Int) : Named { override val name: String get() = "v"; fun twice() = raw * 2 }
            class Deleg(n: Named) : Named by n
            class Over @JvmOverloads constructor(val a: Int = 1, val b: Int = 2) { @JvmOverloads fun o(x: Int = 1, y: Int = 2) {} }
            sealed class Sealed { class One : Sealed(); object Two : Sealed() }
            fun top() { val o = object : Base() { override fun work() {} }; class Local : Base(); val r = object : Runnable { override fun run() {} } }
            val topProp = 1
            private fun topPrivate() {}
            class KImpl : JIface { override fun act() {}; override fun dflt() {} }
            class KSubOfJava : JRoot() { override fun jr() {} }
            class Plain
            annotation class An
            """;

    private static final String BROKEN = "\nclass Broken : Base(, Missing { fun m() { missing(; K(\n";

    private static final List<Metric> METRICS = List.of(ClassMetrics.DEPTH_OF_INHERITANCE, ClassMetrics.NUM_CHILDREN,
            ClassMetrics.NUM_SUBCLASSES, ClassMetrics.NUM_INTERFACES_IMPLEMENTED,
            InterfaceMetrics.NUM_IMPLEMENTATIONS, InterfaceMetrics.NUM_SUBINTERFACES);

    private static final String MODULE = "light_idea_test_case";

    private PsiFile hFile;

    private List<PsiFile> hierarchy(String extraKotlin) {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("h/JRoot.java", """
                package h;
                public class JRoot { public void jr() {} protected int jf; private int jp; public static int JS; public static void js() {} }
                """));
        files.add(myFixture.addFileToProject("h/JIface.java",
                "package h;\npublic interface JIface { void act(); default void dflt() {} int CONST = 1; }\n"));
        hFile = myFixture.addFileToProject("h/H.kt", H + extraKotlin);
        files.add(hFile);
        files.add(myFixture.addFileToProject("h/JSub.java", """
                package h;
                public class JSub extends Base { public JSub() { super(1, 2, 3); } @Override public void work() {} @Override protected void hook() {} }
                """));
        files.add(myFixture.addFileToProject("h/JShape.java", """
                package h;
                public class JShape implements Shape { public double area() { return 1; } public int getSides() { return 1; }
                    public String getTag() { return ""; } public void setTag(String t) {} }
                """));
        files.add(myFixture.addFileToProject("o/JFar.java", """
                package o;
                public class JFar extends h.Mid { public double area() { return 1; } public int getPending() { return 1; } public void todo() {} }
                """));
        return files;
    }

    /// The values of the metric, which must hold the listed rows and give 0 to every other one, and none to the rows
    /// that have no value.
    private void assertValues(Metric metric, List<PsiFile> files, Map<String, Double> expected, String... absent) {
        final Map<String, Double> values = calculate(metric, files);
        for (final Map.Entry<String, Double> entry : expected.entrySet()) {
            assertEquals(metric.getId() + " " + entry.getKey() + " in " + values, entry.getValue(),
                    values.get(entry.getKey()));
        }
        for (final Map.Entry<String, Double> entry : values.entrySet()) {
            if (!expected.containsKey(entry.getKey())) {
                assertEquals(metric.getId() + " " + entry.getKey() + " in " + values, 0.0, entry.getValue());
            }
        }
        for (final String key : absent) {
            assertFalse(metric.getId() + " has a value for " + key, values.containsKey(key));
        }
    }

    private static Map<String, Double> of(Object... keysAndValues) {
        final Map<String, Double> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], ((Number) keysAndValues[i + 1]).doubleValue());
        }
        return map;
    }

    private void assertHierarchyValues(List<PsiFile> files) {
        assertValues(ClassMetrics.DEPTH_OF_INHERITANCE, files, of(
                "h.Base", 2, "h.Mid", 3, "h.Leaf", 4, "h.KSubOfJava", 2, "h.Sealed.One", 2, "h.Sealed.Two", 2,
                "h.Base.Companion", 1, "h.Deleg", 1, "h.KImpl", 1, "h.Over", 1, "h.Plain", 1, "h.Sealed", 1,
                "h.Single", 1, "h.V", 1, "h.JRoot", 1, "h.JShape", 1, "h.JSub", 3, "o.JFar", 4), "h.E");
        assertValues(ClassMetrics.NUM_CHILDREN, files,
                of("h.Base", 2, "h.Mid", 2, "h.Sealed", 2, "h.JRoot", 2), "h.E");
        assertValues(ClassMetrics.NUM_SUBCLASSES, files,
                of("h.Base", 4, "h.Mid", 2, "h.Sealed", 2, "h.JRoot", 6), "h.E");
        assertValues(ClassMetrics.NUM_INTERFACES_IMPLEMENTED, files, of(
                "h.E", 3, "h.Leaf", 2, "h.Mid", 2, "o.JFar", 2, "h.Base", 1, "h.Deleg", 1, "h.KImpl", 1,
                "h.Single", 1, "h.V", 1, "h.JShape", 1, "h.JSub", 1));
        assertValues(InterfaceMetrics.NUM_IMPLEMENTATIONS, files, of("h.Named", 7, "h.Shape", 5, "h.JIface", 1));
        assertValues(InterfaceMetrics.NUM_SUBINTERFACES, files, of("h.Named", 0, "h.Shape", 0, "h.JIface", 0));
    }

    public void testTheHierarchyOfAMixedProject() {
        assertHierarchyValues(hierarchy(""));
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertHierarchyValues(hierarchy(""));
    }

    static List<PsiFile> twinFiles(CodeInsightTestFixture myFixture) {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("tk/T.kt", """
                package tk
                interface Shape { fun area(): Double; fun describe(): String = "s" }
                interface Named { val name: String }
                open class Figure(val id: Int, protected var weight: Int) : Shape, Named {
                    private var cache = 0
                    override val name: String get() = "f"
                    override fun area(): Double = 0.0
                    open fun scale(k: Int) { weight *= k }
                    fun reset() { cache = 0 }
                    override fun toString(): String = name
                    constructor() : this(0, 0)
                }
                class Square(val side: Int) : Figure(1, 2) {
                    override fun area(): Double = 1.0 * side * side
                    override fun scale(k: Int) {}
                    override fun describe(): String = "sq"
                    fun diagonal(): Int = side
                }
                abstract class Tool { abstract fun use(); open fun clean() {}; fun store() {} }
                class Hammer : Tool() { override fun use() {} }
                enum class Color(val rgb: Int) { RED(1), GREEN(2); fun hex(): String = "" }
                """));
        files.add(myFixture.addFileToProject("tj/Shape.java",
                "package tj;\npublic interface Shape { double area(); default String describe() { return \"s\"; } }\n"));
        files.add(myFixture.addFileToProject("tj/Named.java", "package tj;\npublic interface Named { String getName(); }\n"));
        files.add(myFixture.addFileToProject("tj/Figure.java", """
                package tj;
                public class Figure implements Shape, Named {
                    public final int id; protected int weight; private int cache = 0;
                    public Figure(int id, int weight) { this.id = id; this.weight = weight; }
                    public Figure() { this(0, 0); }
                    public String getName() { return "f"; }
                    public double area() { return 0.0; }
                    public void scale(int k) { weight *= k; }
                    public final void reset() { cache = 0; }
                    public String toString() { return getName(); }
                }
                """));
        files.add(myFixture.addFileToProject("tj/Square.java", """
                package tj;
                public final class Square extends Figure {
                    public final int side;
                    public Square(int side) { super(1, 2); this.side = side; }
                    public double area() { return 1.0 * side * side; }
                    public void scale(int k) {}
                    public String describe() { return "sq"; }
                    public final int diagonal() { return side; }
                }
                """));
        files.add(myFixture.addFileToProject("tj/Tool.java",
                "package tj;\npublic abstract class Tool { public abstract void use(); public void clean() {} public final void store() {} }\n"));
        files.add(myFixture.addFileToProject("tj/Hammer.java",
                "package tj;\npublic final class Hammer extends Tool { public void use() {} }\n"));
        files.add(myFixture.addFileToProject("tj/Color.java", """
                package tj;
                public enum Color { RED(1), GREEN(2); public final int rgb; Color(int rgb) { this.rgb = rgb; } public final String hex() { return ""; } }
                """));
        return files;
    }

    // The values of the table of the twin fixture, the same in Kotlin (tk) and in Java (tj)
    public void testTwinClassesGiveTheSameValuesInKotlinAndInJava() {
        final List<PsiFile> files = twinFiles(myFixture);

        final Map<Metric, Map<String, Double>> expected = new LinkedHashMap<>();
        expected.put(ClassMetrics.DEPTH_OF_INHERITANCE, of("Figure", 1, "Hammer", 2, "Square", 2, "Tool", 1));
        expected.put(ClassMetrics.NUM_CHILDREN, of("Figure", 1, "Tool", 1, "Hammer", 0, "Square", 0));
        expected.put(ClassMetrics.NUM_SUBCLASSES, of("Figure", 1, "Tool", 1, "Hammer", 0, "Square", 0));
        expected.put(ClassMetrics.NUM_INTERFACES_IMPLEMENTED,
                of("Color", 3, "Figure", 2, "Square", 2, "Hammer", 0, "Tool", 0));
        expected.put(InterfaceMetrics.NUM_IMPLEMENTATIONS, of("Named", 2, "Shape", 2));
        expected.put(InterfaceMetrics.NUM_SUBINTERFACES, of("Named", 0, "Shape", 0));
        for (final Map.Entry<Metric, Map<String, Double>> metric : expected.entrySet()) {
            final Map<String, Double> values = calculate(metric.getKey(), files);
            for (final String prefix : List.of("tk.", "tj.")) {
                final Map<String, Double> own = new LinkedHashMap<>();
                for (final Map.Entry<String, Double> entry : values.entrySet()) {
                    if (entry.getKey().startsWith(prefix)) {
                        own.put(entry.getKey().substring(prefix.length()), entry.getValue());
                    }
                }
                assertEquals(metric.getKey().getId() + " of " + prefix + " in " + values, metric.getValue(), own);
            }
        }
    }

    public void testSubinterfacesInBothDirections() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("si/I.kt", """
                        package si
                        interface KI { fun a() }
                        interface KSub : KI, JI { fun b() }
                        interface KLeaf : JSubI
                        class KC : KLeaf { override fun a() {}; override fun j() {} }
                        """),
                myFixture.addFileToProject("si/JI.java", "package si; public interface JI { void j(); }"),
                myFixture.addFileToProject("si/JSubI.java", "package si; public interface JSubI extends KI { }"));
        assertEquals(of("si.KI", 3, "si.JI", 1, "si.JSubI", 1, "si.KSub", 0, "si.KLeaf", 0),
                calculate(InterfaceMetrics.NUM_SUBINTERFACES, files));
        assertEquals(of("si.KI", 1, "si.JI", 0, "si.JSubI", 1, "si.KSub", 0, "si.KLeaf", 1),
                calculate(InterfaceMetrics.NUM_IMPLEMENTATIONS, files));
        assertEquals(3.0, calculate(ClassMetrics.NUM_INTERFACES_IMPLEMENTED, files).get("si.KC"));
    }

    // The platform search also finds the object expression and the local class of top(), which are no children
    public void testLocalClassesObjectExpressionsAndEnumEntriesAreNoInheritors() {
        final List<PsiFile> files = hierarchy("");
        files.add(myFixture.addFileToProject("h/En.kt", "package h\nenum class En { A, B { } }\n"));
        assertEquals(2.0, calculate(ClassMetrics.NUM_CHILDREN, files).get("h.Base"));
        assertEquals(4.0, calculate(ClassMetrics.NUM_SUBCLASSES, files).get("h.Base"));
        for (final Metric metric : List.of(ClassMetrics.DEPTH_OF_INHERITANCE, ClassMetrics.NUM_CHILDREN,
                ClassMetrics.NUM_SUBCLASSES)) {
            final Map<String, Double> values = calculate(metric, files);
            assertFalse(values.toString(), values.containsKey("h.En"));
            assertFalse(values.toString(), values.containsKey("h.En.A"));
            assertFalse(values.toString(), values.containsKey("h.En.B"));
        }
        final Map<String, Double> implemented = calculate(ClassMetrics.NUM_INTERFACES_IMPLEMENTED, files);
        assertEquals(3.0, implemented.get("h.En"));
        assertEquals(3.0, implemented.get("h.E"));
        assertEquals(1.0, implemented.get("h.Base"));
    }

    public void testAKotlinClassOfAnotherPlatformIsNoChild() {
        final PsiFile java = myFixture.addFileToProject("js/JA.java", "package js; public class JA { public void m() {} }");
        final PsiFile kotlin = myFixture.addFileToProject("js/K.kt", "package js\nclass KA : JA() { override fun m() {} }\n");
        final List<PsiFile> files = List.of(java, kotlin);
        assertEquals(1.0, calculate(ClassMetrics.NUM_CHILDREN, files).get("js.JA"));
        KotlinPlatforms.declareJs(getModule());
        assertEquals(0.0, calculate(ClassMetrics.NUM_CHILDREN, files).get("js.JA"));
    }

    // Every class of a file is searched once per run, however many metrics ask and whichever node of the file asks:
    // each node has its own fake file, so the file that counts is that of the declaration
    public void testTheInheritorsOfTheClassesOfAFileAreSearchedOnce() {
        final List<PsiFile> files = hierarchy("");
        final KtFile kotlin = (KtFile) hFile;
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final InheritorMap map = context.get(InheritorMap.INPUT);
        final PsiClass base = node(kotlin, "Base");
        final PsiClass mid = node(kotlin, "Mid");
        assertEquals(4, map.getInheritors(base).size());
        assertEquals(2, map.getInheritors(mid).size());
        assertEquals(4, map.getInheritors(base).size());
        assertEquals(2, map.getInheritors(mid).size());
        assertEquals(2, map.searches());

        // not the object expression and the local class of top() nor the body of E.B, which project.pf counts from their
        // side: what Java sees of them may lack supertypes
        final InheritorMap allMap = new SimpleRunContext(getProject(), new AnalysisScope(getProject()))
                .get(InheritorMap.INPUT);
        assertEquals(4, allMap.getInheritorsWithAnonymousAndLocal(base).size());
        assertEquals(4, allMap.getInheritors(base).size());
        assertEquals(0, allMap.getInheritorsWithAnonymousAndLocal(node(kotlin, "E")).size());
        assertEquals(2, allMap.searches());

        final PsiFile two = myFixture.addFileToProject("p/Two.java", "package p; public class Two { } class Other { }");
        final RunContext javaContext = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final InheritorMap javaMap = javaContext.get(InheritorMap.INPUT);
        final PsiClass[] classes = ((com.intellij.psi.PsiJavaFile) two).getClasses();
        assertEquals(2, classes.length);
        javaMap.getInheritors(classes[0]);
        javaMap.getInheritors(classes[1]);
        javaMap.getInheritors(classes[0]);
        javaMap.getInheritors(classes[1]);
        assertEquals(2, javaMap.searches());
        assertFalse(files.isEmpty());
    }

    private static PsiClass node(KtFile file, String name) {
        for (final Map.Entry<PsiElement, PsiClass> entry : KotlinGraph.nodes(file).entrySet()) {
            if (entry.getKey() instanceof KtClassOrObject aClass && name.equals(aClass.getName())) {
                return entry.getValue();
            }
        }
        throw new AssertionError("no node for " + name);
    }

    // The roots and the leaves of the four levels: one row per package, with the Kotlin and the Java classes added
    public void testRootAndLeafClassesOfAMixedProject() {
        final List<PsiFile> files = hierarchy("");
        for (final Metric metric : List.of(PackageMetrics.NUM_LEAF_CLASSES, PackageMetrics.NUM_LEAF_CLASSES_RECURSIVE)) {
            assertEquals(metric.getId(), of("h", 17, "o", 1), calculate(metric, files));
        }
        for (final Metric metric : List.of(PackageMetrics.NUM_ROOT_CLASSES, PackageMetrics.NUM_ROOT_CLASSES_RECURSIVE)) {
            // E, an enum, is a root
            assertEquals(metric.getId(), of("h", 12, "o", 0), calculate(metric, files));
        }
        assertEquals(18.0, calculate(ModuleMetrics.NUM_LEAF_CLASSES, files).get(MODULE));
        assertEquals(18.0, calculate(ProjectMetrics.NUM_LEAF_CLASSES, files).get("project"));
        assertEquals(12.0, calculate(ModuleMetrics.NUM_ROOT_CLASSES, files).get(MODULE));
        assertEquals(12.0, calculate(ProjectMetrics.NUM_ROOT_CLASSES, files).get("project"));
    }

    public void testRootAndLeafClassesOfTheTwinFixture() {
        final List<PsiFile> files = twinFiles(myFixture);
        for (final Metric metric : List.of(PackageMetrics.NUM_LEAF_CLASSES, PackageMetrics.NUM_LEAF_CLASSES_RECURSIVE)) {
            assertEquals(metric.getId(), of("tk", 3, "tj", 3), calculate(metric, files));
        }
        for (final Metric metric : List.of(PackageMetrics.NUM_ROOT_CLASSES, PackageMetrics.NUM_ROOT_CLASSES_RECURSIVE)) {
            // with Color, an enum
            assertEquals(metric.getId(), of("tk", 3, "tj", 3), calculate(metric, files));
        }
        assertEquals(6.0, calculate(ModuleMetrics.NUM_LEAF_CLASSES, files).get(MODULE));
        assertEquals(6.0, calculate(ProjectMetrics.NUM_LEAF_CLASSES, files).get("project"));
        assertEquals(6.0, calculate(ModuleMetrics.NUM_ROOT_CLASSES, files).get(MODULE));
        assertEquals(6.0, calculate(ProjectMetrics.NUM_ROOT_CLASSES, files).get("project"));
    }

    // as for Java, an enum class extends no class of the project, so it is a root; its entries are not counted
    public void testAnEnumClassIsARootClass() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("r/K.kt",
                "package r\nenum class E { A, B { }; open fun f() = 0 }\ndata class D(val x: Int)\nopen class C\n"
                        + "class S : C()\ninterface I\n"));
        assertEquals(3.0, calculate(PackageMetrics.NUM_ROOT_CLASSES, files).get("r"));
    }

    // A Kotlin class of another platform is no heir: JA is a leaf again
    public void testALeafAgainWhenItsOnlyHeirIsOfAnotherPlatform() {
        final PsiFile java = myFixture.addFileToProject("js/JA.java", "package js; public class JA { public void m() {} }");
        final PsiFile kotlin = myFixture.addFileToProject("js/K.kt", "package js\nclass KA : JA() { override fun m() {} }\n");
        final List<PsiFile> files = List.of(java, kotlin);
        assertEquals(1.0, calculate(PackageMetrics.NUM_LEAF_CLASSES, files).get("js"));
        KotlinPlatforms.declareJs(getModule());
        assertEquals(1.0, calculate(PackageMetrics.NUM_LEAF_CLASSES, files).get("js"));
    }

    // A file half written: no metric throws and the rest of the file keeps its values
    public void testAFileHalfWrittenThrowsNothing() {
        final List<PsiFile> files = hierarchy(BROKEN);
        for (final Metric metric : METRICS) {
            calculate(metric, files);
        }
        final Map<String, Double> dit = calculate(ClassMetrics.DEPTH_OF_INHERITANCE, files);
        assertEquals(dit.toString(), 4.0, dit.get("h.Leaf"));
        assertEquals(dit.toString(), 3.0, dit.get("h.Broken"));
        assertEquals(3.0, calculate(ClassMetrics.NUM_CHILDREN, files).get("h.Base"));
    }
}
