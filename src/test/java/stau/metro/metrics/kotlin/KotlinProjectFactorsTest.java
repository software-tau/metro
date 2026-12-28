package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The factors of the project over the Kotlin classes (`project.mif`, `project.pf`, `project.mhf`, `project.ahf` and
/// `project.aif`): each class of the graph of each Kotlin file counts once in the run, as each Java class does
/// ("Factores del proyecto").
public class KotlinProjectFactorsTest extends MetricTestCase {

    private List<PsiFile> hierarchy() {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("h/JRoot.java", """
                package h;
                public class JRoot { public void jr() {} protected int jf; private int jp; public static int JS; public static void js() {} }
                """));
        files.add(myFixture.addFileToProject("h/JIface.java",
                "package h;\npublic interface JIface { void act(); default void dflt() {} int CONST = 1; }\n"));
        files.add(myFixture.addFileToProject("h/H.kt", KotlinHierarchyTest.H));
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

    /// The numerator and the denominator of the factor, as `n/d`.
    private String factor(Metric metric, List<PsiFile> files) {
        return factor(metric, files, new AnalysisScope(getProject()));
    }

    private String factor(Metric metric, List<PsiFile> files, AnalysisScope scope) {
        final String[] recorded = {null};
        final ResultSink sink = new ResultSink() {
            @Override
            public void record(@NotNull Metric m, @NotNull Object element, double value) {
                throw new AssertionError("a plain value for " + element);
            }

            @Override
            public void record(@NotNull Metric m, @NotNull Object element, double numerator, double denominator) {
                assertTrue(String.valueOf(element), element instanceof Project);
                recorded[0] = (long) numerator + "/" + (long) denominator;
            }

            @Override
            public void record(@NotNull Metric m, @NotNull String key, @NotNull PsiElement element,
                               double numerator, double denominator) {
                throw new AssertionError("a row for " + key);
            }
        };
        final MetricPass pass = MetricPass.of(metric);
        final RunContext context = new SimpleRunContext(getProject(), scope);
        pass.prepare(context);
        pass.begin(sink, context);
        for (final PsiFile file : files) {
            pass.processFile(file, FileElements.of(file));
        }
        pass.end();
        return recorded[0];
    }

    private void assertFactors(String mif, String pf, List<PsiFile> files) {
        assertEquals(mif, KotlinFixtures.inBackground(() -> factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, files)));
        assertEquals(pf, polymorphism(files));
    }

    private void assertHidingAndAttributeFactors(String mhf, String ahf, String aif, List<PsiFile> files) {
        assertEquals(mhf, factor(ProjectMetrics.METHOD_HIDING_FACTOR, files));
        assertEquals(ahf, factor(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, files));
        assertEquals(aif, factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, files));
    }

    private void assertTableValues() {
        final List<PsiFile> twin = KotlinHierarchyTest.twinFiles(myFixture);
        final List<PsiFile> kotlin = List.of(twin.getFirst());
        final List<PsiFile> java = twin.subList(1, twin.size());
        assertFactors("6/27", "6/10", kotlin);
        assertFactors("6/27", "6/10", java);
        assertHidingAndAttributeFactors("6/126", "6/42", "2/9", kotlin);
        assertHidingAndAttributeFactors("6/126", "6/42", "2/9", java);
        final List<PsiFile> hierarchy = hierarchy();
        // the object expression and the local class of top() are subclasses of Base, and the body of E.B is one of E.
        // The constructor and twice() of V are two of the 61 written methods. In the polymorphism, the accessors of the
        // properties that only store a value are 9 overrides (overridable, guarded, sides and tag of Mid, pending of
        // Leaf, sides and tag of Single) and 12 possible ones (overridable and guarded of Base)
        assertFactors("63/124", "32/90", hierarchy);
        // Mid overrides two attributes of Base, overridable and guarded, which neither it nor Leaf inherits. JSub, of Java,
        // inherits the nine attributes of Base that are not private, and JFar seven of them and four of Mid; both, the
        // two of JRoot
        assertHidingAndAttributeFactors("70/1403", "46/782", "51/85", hierarchy);
    }

    public void testTheFactorsOfTheTwinAndTheHierarchy() {
        assertTableValues();
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertTableValues();
    }

    // The file class of a multifile class counts once, with the private function of such a file, which Java does not
    // see
    public void testAMultifileClassCountsOnce() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("mf/A.kt", "@file:JvmMultifileClass\n@file:JvmName(\"Multi\")\npackage mf\n"
                        + "fun a() {}\nval pa = 1\nprivate fun hidden() {}"),
                myFixture.addFileToProject("mf/B.kt", "@file:JvmMultifileClass\n@file:JvmName(\"Multi\")\npackage mf\n"
                        + "fun b() {}\nval pb = 2\nclass Real { fun r() {} }"));
        assertFactors("0/4", "0/0", files);
        // the top-level attributes of both files, once each
        assertHidingAndAttributeFactors("1/4", "0/2", "0/2", files);
    }

    // The parameters of an annotation class are methods, as the members of a Java annotation (I1 of the review)
    public void testTheParametersOfAnAnnotationClassAreMethods() {
        final List<PsiFile> kotlin = List.of(myFixture.addFileToProject("an/An.kt",
                "package an\nannotation class An(val x: Int, val y: String)\nclass P\n"));
        final List<PsiFile> java = List.of(
                myFixture.addFileToProject("aj/An.java", "package aj; public @interface An { int x(); String y(); }"),
                myFixture.addFileToProject("aj/P.java", "package aj; class P { }"));
        assertEquals("0/2", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, java));
        assertHidingAndAttributeFactors("0/2", "0/0", "0/0", java);
        assertEquals("0/2", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, kotlin));
        assertHidingAndAttributeFactors("0/2", "0/0", "0/0", kotlin);
    }

    // A Kotlin class of another platform is no subclass
    public void testAKotlinClassOfAnotherPlatformIsNoSubclass() {
        final PsiFile java = myFixture.addFileToProject("js/JA.java", "package js; public class JA { public void m() {} }");
        final PsiFile kotlin = myFixture.addFileToProject("js/K.kt", """
                package js
                class KA : JA() { override fun m() { object : JA() { override fun m() {} } } }
                """);
        final List<PsiFile> files = List.of(java, kotlin);
        assertEquals("2/2", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
        assertEquals("0/2", factor(ProjectMetrics.METHOD_HIDING_FACTOR, files));
        KotlinPlatforms.declareJs(getModule());
        assertEquals("0/0", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
        assertEquals("0/0", factor(ProjectMetrics.METHOD_HIDING_FACTOR, files));
        // nor when the settings measure the file, whose classes Java does not see
        KotlinFixtures.measure(getTestRootDisposable(), false, false, true);
        assertEquals("0/0", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
    }

    // The definition of the factor (Brito e Abreu, MOOD) takes every class, so the classes without a name take part in
    // both languages
    public void testObjectExpressionsLocalClassesAndEnumEntriesTakePartInThePolymorphismFactor() {
        final List<PsiFile> kotlin = List.of(myFixture.addFileToProject("ak/K.kt", """
                package ak
                interface Task { fun go() }
                open class Base { open fun work() {}; open fun other() {} }
                enum class E { A, B { override fun f() {} }; open fun f() {} }
                class Host {
                    val field = object : Base() { override fun work() {} }
                    fun m() {
                        class Local : Base(), Task { override fun other() {}; override fun go() {}; fun own() {} }
                        val task = object : Task {
                            override fun go() {}
                            inner class In : Base() { override fun work() {} }
                        }
                    }
                }
                fun top() = object : Base() {}
                """));
        final List<PsiFile> java = List.of(
                myFixture.addFileToProject("aj/Task.java", "package aj; interface Task { void go(); }"),
                myFixture.addFileToProject("aj/Base.java", "package aj; class Base { void work() {} void other() {} }"),
                myFixture.addFileToProject("aj/E.java",
                        "package aj; enum E { A, B { @Override void f() {} }; void f() {} }"),
                myFixture.addFileToProject("aj/Host.java", """
                        package aj;
                        class Host {
                            final Base field = new Base() { @Override void work() {} };
                            void m() {
                                class Local extends Base implements Task {
                                    @Override void other() {} @Override public void go() {} void own() {}
                                }
                                Task task = new Task() {
                                    @Override public void go() {}
                                    class In extends Base { @Override void work() {} }
                                };
                            }
                            static Base top() { return new Base() {}; }
                        }
                        """));
        // overrides: work in field and In, other in Local, go in Local and task, f in B. Possible: work and other in
        // field, Local, In and top; go in Local and task; f in B
        assertEquals("6/11", factor(ProjectMetrics.POLYMORPHISM_FACTOR, java));
        assertEquals("6/11", factor(ProjectMetrics.POLYMORPHISM_FACTOR, kotlin));
    }

    public void testAnObjectExpressionOverridesAMethodOfJavaAndAnAnonymousClassOneOfKotlin() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("ax/JBase.java", "package ax; public class JBase { public void m() {} }"),
                myFixture.addFileToProject("ax/K.kt", """
                        package ax
                        open class KBase { open fun n() {} }
                        val o = object : JBase() { override fun m() {} }
                        """),
                myFixture.addFileToProject("ax/JUser.java",
                        "package ax; class JUser { Object o = new KBase() { @Override public void n() {} }; }"));
        assertEquals("2/2", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
        // outside the scope the object expression is no subclass, and its override does not count
        assertEquals("1/1", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files.subList(1, 3),
                scopeOf(files.subList(1, 3))));
        assertEquals("0/0", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files.subList(0, 1),
                scopeOf(files.subList(0, 1))));
    }

    // What the language adds to a class without a name is not a method that somebody wrote, as in one with a name
    public void testTheMethodsThatNobodyWroteInAnObjectExpressionDoNotCount() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("aw/K.kt", """
                package aw
                interface Named { val name: String; fun hi() }
                class Real : Named { override val name = "r"; override fun hi() {} }
                val delegated = object : Named by Real() {}
                val stored = object : Named { override val name = "s"; override fun hi() {} }
                val computed = object : Named { override val name get() = "c"; override fun hi() {} }
                """));
        // Named.getName and Named.hi in the four classes; both in Real, stored and computed, and neither in delegated
        assertEquals("6/8", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
    }

    // Java sees a local class that extends another local class as one without a superclass: what it extends and what it
    // overrides come from the compiler
    public void testALocalClassThatExtendsAnotherLocalClassTakesPart() {
        final List<PsiFile> kotlin = List.of(myFixture.addFileToProject("al/K.kt", """
                package al
                open class Base { open fun work() {}; open fun other() {} }
                fun top() {
                    open class Local : Base() { override fun work() {}; open fun mine() {} }
                    class Local2 : Local() { override fun mine() {}; override fun other() {} }
                }
                """));
        final List<PsiFile> java = List.of(
                myFixture.addFileToProject("ajl/Base.java", "package ajl; class Base { void work() {} void other() {} }"),
                myFixture.addFileToProject("ajl/Host.java", """
                        package ajl;
                        class Host {
                            void top() {
                                class Local extends Base { @Override void work() {} void mine() {} }
                                class Local2 extends Local { @Override void mine() {} @Override void other() {} }
                            }
                        }
                        """));
        // work in Local, mine and other in Local2; work and other in the two classes, and mine in Local2
        assertEquals("3/5", factor(ProjectMetrics.POLYMORPHISM_FACTOR, java));
        assertEquals("3/5", polymorphism(kotlin));
    }

    // For Java the method overrides that of java.lang.Object, but it is that of the local class that it extends
    public void testAMethodOfObjectOverriddenInALocalClassOfALocalClassTakesPart() {
        final List<PsiFile> java = List.of(
                myFixture.addFileToProject("lj/Base.java",
                        "package lj; class Base { @Override public int hashCode() { return 1; } }"),
                myFixture.addFileToProject("lj/Host.java", """
                        package lj;
                        class Host {
                            void text() {
                                class L { @Override public String toString() { return "1"; } }
                                class M extends L { @Override public String toString() { return "2"; } }
                                Object o = new L() { @Override public String toString() { return "3"; } };
                            }
                            void same() {
                                class L { @Override public boolean equals(Object o) { return false; } }
                                class M extends L { @Override public boolean equals(Object o) { return true; } }
                            }
                            void hash() {
                                class L extends Base { @Override public int hashCode() { return 2; } }
                                class M extends L { @Override public int hashCode() { return 3; } }
                                Object o = new L() {};
                            }
                        }
                        """));
        final List<PsiFile> kotlin = List.of(myFixture.addFileToProject("lk/K.kt", """
                package lk
                open class Base { override fun hashCode() = 1 }
                fun text() {
                    open class L { override fun toString() = "1" }
                    class M : L() { override fun toString() = "2" }
                    val o = object : L() { override fun toString() = "3" }
                }
                fun same() {
                    open class L { override fun equals(other: Any?) = false }
                    class M : L() { override fun equals(other: Any?) = true }
                }
                fun hash() {
                    open class L : Base() { override fun hashCode() = 2 }
                    class M : L() { override fun hashCode() = 3 }
                    val o = object : L() {}
                }
                """));
        // text: M and o, of 2; same: M, of 1; hash: L and M, of 3 (o overrides nothing)
        assertEquals("5/6", factor(ProjectMetrics.POLYMORPHISM_FACTOR, java));
        assertEquals("5/6", polymorphism(kotlin));
    }

    // The class that Java sees for an object expression has only the first of its supertypes
    public void testAnObjectExpressionTakesPartThroughAllItsSupertypes() {
        final List<PsiFile> objects = List.of(myFixture.addFileToProject("as/K.kt", """
                package as1
                open class Base { open fun a() {} }
                interface Task { fun b(); val c: Int; var d: Int }
                val one = object : Base(), Task {
                    override fun a() {}
                    override fun b() {}
                    override val c get() = 1
                    override var d get() = 1; set(value) {}
                }
                val two = object : Task, Runnable {
                    override fun b() {}
                    override fun run() {}
                    override val c = 1
                    override var d = 1
                }
                """));
        final List<PsiFile> named = List.of(myFixture.addFileToProject("an2/K.kt", """
                package an2
                open class Base { open fun a() {} }
                interface Task { fun b(); val c: Int; var d: Int }
                class One : Base(), Task {
                    override fun a() {}
                    override fun b() {}
                    override val c get() = 1
                    override var d get() = 1; set(value) {}
                }
                class Two : Task, Runnable {
                    override fun b() {}
                    override fun run() {}
                    override val c = 1
                    override var d = 1
                }
                """));
        // Base.a in one; b, getC, getD and setD of Task in both, where two only stores the values of c and d
        assertEquals("9/9", polymorphism(named));
        assertEquals("9/9", polymorphism(objects));
    }

    // The search of Java finds an object expression as a subclass of a Java interface only if it is written first; each
    // case has a package, and its named twin the same value
    public void testAnObjectExpressionTakesPartThroughTheJavaInterfacesThatItExtends() {
        final List<String[]> cases = List.of(
                new String[] {"1/1", "K(), JT", "override fun b() {}"},
                new String[] {"1/1", "KI, JT", "override fun b() {}"},
                new String[] {"1/1", "Runnable, JT", "override fun run() {}; override fun b() {}"},
                new String[] {"2/2", "JB(), JT", "override fun a() {}; override fun b() {}"},
                new String[] {"2/2", "KI, JT, JB()", "override fun a() {}; override fun b() {}"},
                new String[] {"1/1", "K(), JSub", "override fun b() {}"},
                new String[] {"0/1", "K(), JD", ""},
                new String[] {"1/2", "K(), JD, JT", "override fun b() {}"});
        int number = 0;
        for (final String[] each : cases) {
            for (final String code : List.of("val o = object : %s { %s }", "class Named : %s { %s }",
                    "fun f() { class Local : %s { %s } }", "fun f() { open class L; val o = object : L(), JT%.0s { %s } }")) {
                if (code.contains("open class L;") && !each[1].equals("K(), JT")) {
                    continue;
                }
                final String in = "ji" + ++number;
                final List<PsiFile> files = List.of(
                        java(in, "JT", "interface JT { void b(); }"),
                        java(in, "JSub", "interface JSub extends JT {}"),
                        java(in, "JD", "interface JD { default void d() {} }"),
                        java(in, "JB", "class JB { public void a() {} }"),
                        myFixture.addFileToProject(in + "/K.kt", "package " + in + "\nopen class K\ninterface KI\n"
                                + code.formatted(each[1], each[2]) + "\n"));
                assertEquals(code + " of " + each[1], each[0], polymorphism(files));
            }
        }
    }

    // Each override of an object is one of the possible ones of its supertypes, so there are never more
    public void testThePolymorphismFactorNeverExceedsOne() {
        final List<PsiFile> files = List.of(
                java("jo", "JT", "interface JT { void b(); String name(); }"),
                java("jo", "JSub", "interface JSub extends JT { @Override void b(); void c(); }"),
                java("jo", "JB", "class JB { public void a() {} @Override public String toString() { return null; } }"),
                myFixture.addFileToProject("jo/K.kt", """
                        package jo
                        value class Size(val pixels: Int)
                        interface KI { fun k(); fun unseen(size: Size) {} }
                        abstract class KB : JB(), JSub { override fun a() {} }
                        enum class E : JT { X { override fun b() {} }; override fun b() {} }
                        val one = object : KI, JT { override fun k() {}; override fun b() {}; override fun unseen(size: Size) {} }
                        val two = object : KB(), KI {
                            override fun a() {}
                            override fun b() {}
                            override fun c() {}
                            override fun k() {}
                            override fun toString() = ""
                        }
                        fun f() {
                            open class L : KB(), KI { override fun b() {}; override fun c() {}; override fun k() {} }
                            val three = object : L(), JT { override fun c() {}; override fun name() = "" }
                        }
                        """));
        // b and name of JT in JSub, KB, E, X, one, two, L and three, but not in the interface: 7 classes; c of JSub in KB,
        // two, L and three; a and toString of JB in the same four; k and unseen of KI in one, two, L and three
        // overrides: a in KB; b in E, X, one, two and L; k in one, two and L; a, c and toString in two; c in L and in three;
        // name in three; unseen, which Java does not see for its value class, in one
        assertEquals("16/34", polymorphism(files));
    }

    private PsiFile java(String in, String name, String code) {
        return myFixture.addFileToProject(in + "/" + name + ".java", "package " + in + "; public " + code);
    }

    // The setter that an object adds to a property that can only be read overrides nothing, nor does a method of a
    // supertype of a library
    public void testAnObjectExpressionOverridesOnlyWhatItsSupertypesHave() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("ao/K.kt", """
                package ao
                interface Named { val name: String }
                val o = object : Runnable, Named {
                    override fun run() {}
                    override var name get() = ""; set(value) {}
                    fun own() {}
                }
                """));
        assertEquals("1/1", polymorphism(files));
        // of two classes with the same simple name, it is a subclass of the one that it names
        final List<PsiFile> homonyms = List.of(
                myFixture.addFileToProject("h1/K.kt", "package h1\nopen class Base { open fun a() {}; open fun b() {} }\n"),
                myFixture.addFileToProject("h2/K.kt", "package h2\nopen class Base { open fun a() {} }\n"),
                myFixture.addFileToProject("h3/K.kt",
                        "package h3\nval o = object : Runnable, h2.Base() { override fun run() {}; override fun a() {} }\n"));
        assertEquals("1/1", polymorphism(homonyms));
    }

    // The body of an enum entry has no file of its own for the search: its file counts wherever the entry is
    public void testTheBodyOfAnEnumEntryCountsWhereverItIsInItsFile() {
        final String e = "enum class E { A { override fun f() {} }, B { override fun f() {} }; abstract fun f() }\n";
        final String classes = "open class Base { open fun a() {} }\nclass Sub : Base() { override fun a() {} }\n";
        assertEquals("2/2", polymorphism(List.of(myFixture.addFileToProject("e1/K.kt", "package e1\n" + e))));
        assertEquals("3/3", polymorphism(List.of(myFixture.addFileToProject("e2/K.kt", "package e2\n" + e + classes))));
        assertEquals("3/3", polymorphism(List.of(myFixture.addFileToProject("e3/K.kt", "package e3\n" + classes + e))));
        assertEquals("2/2", polymorphism(List.of(myFixture.addFileToProject("e4/E.java",
                "package e4; enum E { A { void f() {} }, B { void f() {} }; abstract void f(); }"))));
    }

    // The metrics of a run share the inheritors: asking for the anonymous and local ones changes none of the others
    public void testThePolymorphismFactorLeavesTheOtherMetricsOfItsRunAsTheyAre() {
        final PsiFile first = myFixture.addFileToProject("sh/A.kt", """
                package sh
                enum class E { A { override fun f() {} }, B { override fun f() {} }; abstract fun f() }
                class Sub : Base(), Task { override fun a() {}; override fun go() {} }
                class Sub2 : Base()
                interface SubTask : Task
                """);
        final PsiFile second = myFixture.addFileToProject("sh/B.kt", """
                package sh
                open class Base { open fun a() {}; protected fun p() {}; protected val q = 1 }
                interface Task { fun go() }
                """);
        final List<Metric> others = List.of(ClassMetrics.NUM_CHILDREN, ClassMetrics.NUM_SUBCLASSES,
                InterfaceMetrics.NUM_IMPLEMENTATIONS, InterfaceMetrics.NUM_SUBINTERFACES, MethodMetrics.NUM_OVERRIDES,
                MethodMetrics.NUM_IMPLEMENTATIONS, ProjectMetrics.NUM_LEAF_CLASSES,
                ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, ProjectMetrics.METHOD_HIDING_FACTOR);
        final List<Metric> withTheFactor = new ArrayList<>(List.of(ProjectMetrics.POLYMORPHISM_FACTOR));
        withTheFactor.addAll(others);
        for (final List<PsiFile> files : List.of(List.of(first, second), List.of(second, first))) {
            final Map<Metric, Map<String, Double>> alone = run(others, files);
            assertEquals(2.0, alone.get(ClassMetrics.NUM_CHILDREN).get("sh.Base"));
            final Map<Metric, Map<String, Double>> together = run(withTheFactor, files);
            // f in A and B, a and go in Sub; f could be overridden in both entries, a in Sub and Sub2 and go in Sub
            assertEquals(Map.of("project", 4.0 / 5.0), together.remove(ProjectMetrics.POLYMORPHISM_FACTOR));
            assertEquals(alone, together);
        }
    }

    private Map<Metric, Map<String, Double>> run(List<Metric> metrics, List<PsiFile> files) {
        return KotlinFixtures.calculateInBackground(getProject(), new AnalysisScope(getProject()), metrics, files);
    }

    // Off the EDT, which the compiler refuses when it is asked for what a method overrides
    private String polymorphism(List<PsiFile> files) {
        return KotlinFixtures.inBackground(() -> factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
    }

    // The compiler overflows the stack on the function with the huge expression, whose classes are then unknown; the
    // rest of the file counts
    public void testAHugeExpressionLosesOnlyTheObjectExpressionsOfItsFunction() {
        final PsiFile file = myFixture.addFileToProject("ah/K.kt", """
                package ah
                interface Task { fun go() }
                class Named : Task { override fun go() {} }
                fun big(a: Int): Int {
                    val task = object : Runnable { override fun run() {} }
                    return a%s
                }
                """.formatted(" + a".repeat(1_999)));
        final String factor = KotlinFixtures.inBackground(() -> factor(ProjectMetrics.POLYMORPHISM_FACTOR, List.of(file)));
        assertEquals("1/1", factor);
    }

    // The 33 metrics of the batch, twice over the hierarchy fixture ("Foco" 12): the same values
    public void testTwoRunsGiveTheSameValues() {
        final List<PsiFile> files = hierarchy();
        final List<Metric> metrics = List.of(ClassMetrics.DEPTH_OF_INHERITANCE, ClassMetrics.NUM_CHILDREN,
                ClassMetrics.NUM_SUBCLASSES, ClassMetrics.NUM_INTERFACES_IMPLEMENTED, ClassMetrics.NUM_ATTRIBUTES_ADDED,
                ClassMetrics.NUM_ATTRIBUTES_INHERITED, ClassMetrics.CLASS_SIZE_ATTRIBUTES,
                ClassMetrics.CLASS_SIZE_OPERATIONS, ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES,
                ClassMetrics.NUM_OPERATIONS_ADDED, ClassMetrics.NUM_OPERATIONS_INHERITED,
                ClassMetrics.NUM_OPERATIONS_OVERRIDDEN, ClassMetrics.LACK_OF_COHESION_OF_METHODS,
                InterfaceMetrics.NUM_IMPLEMENTATIONS, InterfaceMetrics.NUM_SUBINTERFACES,
                InterfaceMetrics.INTERFACE_SIZE_ATTRIBUTES, InterfaceMetrics.INTERFACE_SIZE_OPERATIONS,
                InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES, MethodMetrics.NUM_OVERRIDES,
                MethodMetrics.NUM_IMPLEMENTATIONS,
                PackageMetrics.NUM_LEAF_CLASSES, PackageMetrics.NUM_LEAF_CLASSES_RECURSIVE,
                ModuleMetrics.NUM_LEAF_CLASSES, ProjectMetrics.NUM_LEAF_CLASSES,
                PackageMetrics.NUM_ROOT_CLASSES, PackageMetrics.NUM_ROOT_CLASSES_RECURSIVE,
                ModuleMetrics.NUM_ROOT_CLASSES, ProjectMetrics.NUM_ROOT_CLASSES,
                ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, ProjectMetrics.METHOD_HIDING_FACTOR,
                ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                ProjectMetrics.POLYMORPHISM_FACTOR);
        assertEquals(33, metrics.size());
        final Map<String, Map<String, Double>> first = new LinkedHashMap<>();
        final Map<String, Map<String, Double>> second = new LinkedHashMap<>();
        for (final Metric metric : metrics) {
            first.put(metric.getId(), KotlinFixtures.inBackground(() -> calculate(metric, files)));
        }
        for (final Metric metric : metrics) {
            second.put(metric.getId(), KotlinFixtures.inBackground(() -> calculate(metric, files)));
        }
        assertEquals(first, second);
    }

    public void testACompiledKotlinAncestorIsFromALibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final PsiFile kotlin = myFixture.addFileToProject("j/K.kt", """
                package j
                class KL : kotlin.collections.AbstractList<Int>() {
                    override val size: Int get() = 0
                    override fun get(index: Int): Int = 0
                }
                class Other
                """);
        final PsiFile java = myFixture.addFileToProject("j/JL.java", """
                package j;
                public class JL extends java.util.AbstractList<Integer> {
                    public int size() { return 0; }
                    public Integer get(int index) { return 0; }
                }
                """);
        final PsiFile javaOnKotlin = myFixture.addFileToProject("j/JK.java", """
                package j;
                public class JK extends kotlin.collections.AbstractList<Integer> {
                    public int getSize() { return 0; }
                    public Integer get(int index) { return 0; }
                    kotlin.Pair<Integer, Integer> p() { return null; }
                }
                """);
        assertEquals("0/2", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, List.of(kotlin)));
        assertEquals("0/0", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(kotlin)));
        assertEquals("0/2", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, List.of(java)));
        assertEquals("0/0", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(java)));
        assertEquals("0/3", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, List.of(javaOnKotlin)));
        assertEquals("0/0", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(javaOnKotlin)));
        assertEquals("0/0", factor(ProjectMetrics.POLYMORPHISM_FACTOR, List.of(kotlin, java, javaOnKotlin)));
    }

    // What a class inherits from one of Kotlin are its attributes, whichever the language of the class: not the constant
    // that holds the companion object, and a property whose field is private too
    public void testAJavaClassInheritsTheAttributesOfAKotlinClass() {
        final List<String[]> cases = List.of(
                new String[] {"0/0", "open class B { companion object { fun x() {} } }"},
                new String[] {"1/2", "open class B { protected val q = 1 }"},
                new String[] {"1/2", "open class B { val q = 1; companion object { fun x() {} } }"},
                new String[] {"1/3", "open class B { val q = 1; private val hidden = 1 }"},
                new String[] {"0/0", "interface B { companion object { fun x() {} } }"});
        int number = 0;
        for (final String[] each : cases) {
            final String in = "hk" + ++number;
            final boolean isInterface = each[1].startsWith("interface");
            final PsiFile base = myFixture.addFileToProject(in + "/B.kt", "package " + in + "\n" + each[1] + "\n");
            final PsiFile kotlin = myFixture.addFileToProject(in + "/KH.kt",
                    "package " + in + "\nclass KH : B" + (isInterface ? "" : "()") + "\n");
            final PsiFile java = java(in, "JH", "class JH " + (isInterface ? "implements" : "extends") + " B {}");
            assertEquals(each[1], each[0], factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(base, kotlin)));
            assertEquals(each[1], each[0], factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(base, java)));
        }
        // a field of the heir with the name of the property hides it
        final PsiFile base = myFixture.addFileToProject("hf/B.kt", "package hf\nopen class B { val q = 1; val r = 1 }\n");
        assertEquals("1/4", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                List.of(base, java("hf", "JH", "class JH extends B { int q; }"))));
    }

    // An attribute redeclared by the class, or by an ancestor on the way to its class, is not inherited
    public void testARedeclaredAttributeIsNotInherited() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final PsiFile overridden = myFixture.addFileToProject("r1/K.kt", """
                package r1
                open class Base { open val a = 1; val b = 2; protected val c = 3 }
                open class Mid : Base() { override val a = 5 }
                class Sub : Mid()
                """);
        // Base: 3; Mid: its a, and b and c (2 inherited); Sub: the a of Mid, b and c (3 inherited)
        assertEquals("5/9", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(overridden)));
        final PsiFile computed = myFixture.addFileToProject("r2/K.kt", """
                package r2
                open class Base { open val a = 1; open val b = 2 }
                class Sub : Base() { override val a get() = 5; override val b by lazy { 3 } }
                """);
        // Base: 2; Sub: b, which has state, while a overrides the attribute with no state of its own
        assertEquals("0/3", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(computed)));
        final List<PsiFile> mixed = List.of(
                myFixture.addFileToProject("r3/J.java", "package r3; public class J { protected int f; protected int g; }"),
                myFixture.addFileToProject("r3/K.kt",
                        "package r3\nopen class K : J() { private val f = 1; val String.g: Int get() = 1 }\nclass L : K()\n"),
                myFixture.addFileToProject("r3/M.java", "package r3; public class M extends K { }"));
        // J: 2; K: its f and the g of J, which an extension does not hide (1 inherited); L and M: that g (1 each)
        assertEquals("3/6", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, mixed));
    }

    // The same rules as for Java: the concrete method of a superclass, and not the one of an interface of its signature
    public void testAMethodThatASuperclassImplementsIsNotInheritedFromTheInterface() {
        final PsiFile kotlin = myFixture.addFileToProject("im/K.kt", """
                package im
                interface I { fun size(): Int; val name: String }
                abstract class Base { fun size() = 0; abstract val name: String }
                abstract class C : Base(), I
                """);
        final List<PsiFile> java = addClasses(
                "package jm; public interface I { int size(); String getName(); }",
                "package jm; public abstract class Base { public final int size() { return 0; } public abstract String getName(); }",
                "package jm; public abstract class C extends Base implements I { }");
        // I: 2; Base: 2; C: the size of Base, and both versions of name, which are abstract (3 inherited)
        assertEquals("3/7", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, java));
        assertEquals("3/7", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, List.of(kotlin)));
    }

    public void testTheDependenciesOnACompiledKotlinClassAreNotCounted() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final PsiFile java = myFixture.addFileToProject("d/JU.java", """
                package d;
                public class JU { kotlin.Pair<Integer, Integer> p() { return null; } java.util.List<String> l() { return null; } }
                """);
        final PsiFile kotlin = myFixture.addFileToProject("d/KU.kt", """
                package d
                class KU { fun p(): Pair<Int, Int>? = null; fun l(): java.util.ArrayList<String>? = null }
                """);
        assertEquals(Map.of("d.JU", 0.0), calculate(ClassMetrics.NUM_DEPENDENCIES, List.of(java)));
        assertEquals(Map.of("d.KU", 0.0), calculate(ClassMetrics.NUM_DEPENDENCIES, List.of(kotlin)));
    }

    // The accessors of a property take part in the polymorphism, those that nobody wrote too: an override that only
    // stores a value and one with code are the same override
    public void testAPropertyThatOverridesAnotherIsAnOverrideWithCodeOrWithout() {
        final String[][] cases = {
                {"open class P { open val s = 2; open fun m() = 1 }\n"
                        + "class C : P() { override val s: Int get() = 4; override fun m() = 2 }", "2/2"},
                {"interface P { val key: String }\nclass A(override val key: String) : P\n"
                        + "class B : P { override val key = \"b\" }\n"
                        + "class C : P { override val key get() = \"c\" }", "3/3"},
                // the getters of s and t and the setter of t, for each of the two subclasses; u is final
                {"open class P { open val s = 2; open var t = 3; val u = 1 }\n"
                        + "class C : P() { override val s: Int get() = 4; override var t = 5 }\nclass D : P()", "3/6"},
        };
        int i = 0;
        for (final String[] c : cases) {
            final String in = "po" + i++;
            final PsiFile file = myFixture.addFileToProject(in + "/K.kt", "package " + in + "\n" + c[0] + "\n");
            assertEquals(c[0], c[1], factor(ProjectMetrics.POLYMORPHISM_FACTOR, List.of(file)));
        }
    }

    // A value class in the signature, `reified` or `@JvmSynthetic` leave a function out of what Java sees, but somebody
    // wrote it
    public void testTheFunctionsAndTheConstructorsThatJavaDoesNotSeeCount() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = List.of(myFixture.addFileToProject("jh/K.kt", """
                package jh
                open class K {
                    inline fun <reified T> re(x: Any) = x is T
                    fun vc(m: Cents) = m
                    suspend fun su() { }
                    @JvmName("other") fun nm() { }
                    @JvmSynthetic fun sy() { }
                    @JvmOverloads fun ov(a: Int = 1, b: Int = 2) = a + b
                    private fun pr() { }
                    companion object {
                        @JvmStatic fun st() { }
                        private fun cp() { }
                    }
                }
                @JvmInline
                value class Cents(val v: Long) {
                    fun f() = v
                }
                class Other : K()
                """));
        // 11 written methods, the constructor of Cents among them, and the six of K that Other inherits
        assertEquals("6/17",
                KotlinFixtures.inBackground(() -> factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, files)));
        // pr and cp are hidden to the three other classes
        assertEquals("6/33", factor(ProjectMetrics.METHOD_HIDING_FACTOR, files));
    }

    public void testAhfTakesTheVisibilityOfTheClassOfTheGraph() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final String[][] cases = {
                {"class O { companion object { const val C = 1 } }", "0/2"},
                {"class O { private companion object { const val C = 1 } }", "2/2"},
                {"class O { private companion object { @JvmField val C = 1 } }", "2/2"},
                {"class O { private companion object { val C = 1 } }", "2/2"},
                {"open class O { protected companion object { const val C = 1 } }", "0/2"},
                {"internal class O { companion object { const val C = 1 } }", "0/2"},
                {"private class O { companion object { const val C = 1 } }", "0/2"},
                {"class O { companion object { private const val C = 1 } }", "2/2"},
        };
        int i = 0;
        for (final String[] c : cases) {
            final String pkg = "ah" + i++;
            final PsiFile file = myFixture.addFileToProject(pkg + "/O.kt",
                    "package " + pkg + "\n" + c[0] + "\nclass Other\n");
            assertEquals(c[0], c[1], factor(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, List.of(file)));
        }
    }
}
