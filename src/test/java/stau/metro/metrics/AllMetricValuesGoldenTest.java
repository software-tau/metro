package stau.metro.metrics;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.jps.model.java.JavaResourceRootType;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.metrics.dependency.TransitiveCountCheck;
import stau.metro.core.RunAccumulator;
import stau.metro.testutil.ExtraModulesDescriptor;
import stau.metro.testutil.GoldenFiles;
import stau.metro.testutil.GoldenRun;
import stau.metro.testutil.InterruptedMetric;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pins every value of every registered metric over a small three-module project to golden/all-metric-values.txt:
 * one line per value, {@code level, metric id, measured object, numerator, denominator}, sorted. The fixture holds,
 * in one place, each case that a calculator family treats differently (see the files added in addFixture).
 * <p>
 * Modules: the light module "app" (default package, nested packages, test, resource and test resource roots), "lib"
 * (production, test and test resource roots) and "docs" (no Java files).
 */
public class AllMetricValuesGoldenTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String LIB_SRC = "lib_src";
    private static final String DOCS = "docs";
    private static final String DOCS_SRC = "docs_src";
    private static final LightProjectDescriptor THREE_MODULES = new ExtraModulesDescriptor(LIB, DOCS);

    private VirtualFile appTests;
    private VirtualFile libSrc;
    private VirtualFile libTests;
    private VirtualFile docsSrc;
    private VirtualFile appResources;
    private VirtualFile appTestResources;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return THREE_MODULES;
    }

    private Module module(String name) {
        return ModuleManager.getInstance(getProject()).findModuleByName(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB_SRC);
        docsSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + DOCS_SRC);
        appTests = myFixture.getTempDirFixture().findOrCreateDir("tests");
        PsiTestUtil.addSourceRoot(getModule(), appTests, true);
        libTests = VfsTestUtil.createDir(libSrc, "tests");
        PsiTestUtil.addSourceRoot(module(LIB), libTests, true);
        appResources = myFixture.getTempDirFixture().findOrCreateDir("resources");
        PsiTestUtil.addSourceRoot(getModule(), appResources, JavaResourceRootType.RESOURCE);
        appTestResources = myFixture.getTempDirFixture().findOrCreateDir("testResources");
        PsiTestUtil.addSourceRoot(getModule(), appTestResources, JavaResourceRootType.TEST_RESOURCE);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            PsiTestUtil.removeSourceRoot(getModule(), appTests);
            PsiTestUtil.removeSourceRoot(module(LIB), libTests);
            PsiTestUtil.removeSourceRoot(getModule(), appResources);
            PsiTestUtil.removeSourceRoot(getModule(), appTestResources);
            // the temp dir fixture only cleans temp:///src
            ExtraModulesDescriptor.deleteChildren(this, libSrc, docsSrc);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private void addFixture() {
        final VirtualFile src = myFixture.getTempDirFixture().getFile("");
        // app, production: default package
        VfsTestUtil.createFile(src, "Main.java", """
                public class Main {
                    public static void main(String[] args) {
                        System.out.println(com.acme.core.Calc.twice(2));
                    }
                }
                """);
        // nested packages a, a.b, a.b.c (recursive rows); a.X and a.b.Y depend on each other: a class cycle and a
        // package cycle
        VfsTestUtil.createFile(src, "a/X.java", """
                package a;
                import a.b.Y;
                public class X {
                    private int count;
                    public int total;
                    public int use(Y y) { return y.back(this) + count; }
                }
                """);
        VfsTestUtil.createFile(src, "a/b/Y.java", """
                package a.b;
                import a.X;
                public class Y {
                    public int back(X x) { return x.total; }
                }
                """);
        VfsTestUtil.createFile(src, "a/b/c/Deep.java", """
                package a.b.c;
                public class Deep { void only() { } }
                """);
        VfsTestUtil.createFile(src, "a/b/c/readme.txt", "deep\nnotes\n");
        // a three-level inheritance chain: root, intermediate, leaf
        VfsTestUtil.createFile(src, "com/acme/core/Animal.java", """
                package com.acme.core;
                /** The root. */
                public abstract class Animal {
                    /** The name. */
                    protected String name;
                    private int age;
                    public abstract String sound();
                    abstract int legs();
                    public int age() { return age; }
                }
                """);
        VfsTestUtil.createFile(src, "com/acme/core/Mammal.java", """
                package com.acme.core;
                public abstract class Mammal extends Animal {
                    /* the intermediate level */
                    int legs() { return 4; }
                }
                """);
        VfsTestUtil.createFile(src, "com/acme/core/Dog.java", """
                package com.acme.core;
                /** The leaf. */
                public class Dog extends Mammal implements Shape {
                    // TODO teach tricks
                    public String sound() { return "woof"; }
                    public double area() { return 0; }
                    public double perimeter() { return 0; }
                    public Kind kind() { return Kind.A; }
                    @Override public int age() { return super.age() + 1; }
                }
                """);
        VfsTestUtil.createFile(src, "com/acme/core/Calc.java", """
                package com.acme.core;
                import java.util.function.IntUnaryOperator;
                public class Calc {
                    public static int twice(int n) { return n * 2; }
                    static class Inner { int v; void bump() { v++; } }
                    /** Runs things. */
                    int run(int n) {
                        IntUnaryOperator f = x -> x + 1;
                        Runnable r = new Runnable() {
                            int ticks;
                            public void run() { ticks++; }
                            void extra() { }
                        };
                        for (int i = 0; i < n; i++) { n += i; }
                        class Local { int z; int twiceZ() { return twice(z); } }
                        interface LocalShape { double area(); }
                        return f.applyAsInt(n) + new Local().twiceZ() + (int) (n > 0 ? 1 : 0);
                    }
                }
                """);
        VfsTestUtil.createFile(src, "com/acme/core/Kind.java", """
                package com.acme.core;
                /** Kinds. */
                public enum Kind {
                    A { int weight() { return 1; } },
                    B { int weight() { return 2; } };
                    abstract int weight();
                }
                """);
        VfsTestUtil.createFile(src, "com/acme/core/Marker.java", """
                package com.acme.core;
                public @interface Marker { String value() default ""; }
                """);
        VfsTestUtil.createFile(src, "com/acme/core/Shape.java", """
                package com.acme.core;
                /** A top-level interface. */
                public interface Shape {
                    /** Area. */
                    double area();
                    double perimeter();
                    Kind kind();
                }
                """);
        // one method with assert, break, continue, try/catch, throw and a type parameter; an interface with a
        // documented constant, a type parameter and a TODO comment (the constructs the other files lack)
        VfsTestUtil.createFile(src, "com/acme/core/Flow.java", """
                package com.acme.core;
                public class Flow {
                    <T> T flow(int n, T value) throws java.io.IOException {
                        if (value == null) return null;
                        assert n >= 0;
                        for (int i = 0; i < n; i++) {
                            if (i == 1) continue;
                            if (i == 5) break;
                        }
                        try {
                            if (n > 100) throw new IllegalStateException("big");
                        } catch (IllegalStateException e) {
                            return null;
                        }
                        return value;
                    }
                }
                """);
        VfsTestUtil.createFile(src, "com/acme/core/Config.java", """
                package com.acme.core;
                public interface Config<T> {
                    /** The limit. */
                    int LIMIT = 3;
                    // TODO add more settings
                    T value();
                }
                """);
        // a sub-interface in another package
        VfsTestUtil.createFile(src, "com/acme/sub/Round.java", """
                package com.acme.sub;
                import com.acme.core.Shape;
                public interface Round extends Shape { double radius(); }
                """);
        // a package with only abstract and interface methods
        VfsTestUtil.createFile(src, "com/acme/spec/Contract.java", """
                package com.acme.spec;
                public interface Contract { void sign(); int version(); }
                """);
        VfsTestUtil.createFile(src, "com/acme/spec/Template.java", """
                package com.acme.spec;
                public abstract class Template { abstract void fill(); protected abstract int size(); }
                """);
        // a generic type
        VfsTestUtil.createFile(src, "com/acme/core/Box.java", """
                package com.acme.core;
                public class Box<T extends Comparable<T>> {
                    private T item;
                    public T get() { return item; }
                    public void set(T item) { this.item = item; }
                }
                """);
        // packages with only one kind of file: plain text, XML, HTML
        VfsTestUtil.createFile(src, "notes/only.txt", "just\ntext\n");
        VfsTestUtil.createFile(src, "cfg/only.xml", "<!-- cfg -->\n<cfg>\n  <k/>\n</cfg>\n");
        VfsTestUtil.createFile(src, "web/index.html", "<html>\n<body>hi</body>\n</html>\n");
        VfsTestUtil.createFile(src, "com/acme/core/Kinds.kt", """
                package com.acme.core
                /** Kinds. */
                enum class Kinds { A, B }
                // TODO more
                fun label(k: Kinds) = when (k) { Kinds.A -> "a"; Kinds.B -> "b" }
                """);
        // Kotlin that uses Java, in another package
        VfsTestUtil.createFile(src, "com/acme/sub/Links.kt", """
                package com.acme.sub
                import com.acme.core.Calc
                import com.acme.core.C
                class Link(val calc: Calc) { fun both() = C().m() }
                fun useCalc() = Calc.twice(2)
                """);
        // every kind of Kotlin declaration of the rules of rows
        VfsTestUtil.createFile(src, "com/acme/core/Shapes.kt", """
                package com.acme.core
                fun top(a: Int) = a
                fun String.ext() = length
                private fun hidden() {}
                class C(val x: Int) {
                    constructor() : this(0)
                    val twice: Int get() = x * 2
                    var plain = 1
                    init { println(x) }
                    fun m() { fun local() {}; val r = object : Runnable { override fun run() {} }; listOf(1).forEach { } }
                    companion object { fun make() = C() }
                    class Nested
                    object Single
                }
                interface I { fun i() }
                enum class E { A, B }
                annotation class Ann
                object O { fun o() {} }
                """);
        VfsTestUtil.createFile(src, "com/acme/core/notes.xml", "<!-- notes -->\n<a>\n  <b/>\n</a>\n");
        // documented Kotlin, with no use of anything else, so that no Java row changes
        VfsTestUtil.createFile(src, "com/acme/doc/Documented.kt", """
                package com.acme.doc
                /**
                 * A documented class.
                 * @property id the id
                 */
                class Documented(val id: Int, val plain: Int) {
                    /** The name. */
                    val name = "n" // TODO rename
                    /** Doubles. */
                    @Throws(IllegalStateException::class)
                    fun twice(x: Int): Int { assert(x > 0); return if (x > 9) throw IllegalStateException() else x * 2 }
                    fun bare() {}
                    private class Hidden
                }
                /** Top. */
                fun documentedTop() = Documented(1, 2).twice(3)
                """);
        // a Kotlin hierarchy that inherits from nothing of what is above and is inherited by nothing of it, with
        // inheritance in both languages between its own files
        VfsTestUtil.createFile(src, "com/acme/tree/Tree.kt", """
                package com.acme.tree
                interface Node { val label: String; fun size(): Int; fun describe(): String = label }
                abstract class Branch(val children: Int) : Node {
                    protected var visits = 0
                    override val label: String get() = "branch"
                    open fun visit() { visits++ }
                    companion object { const val MAX = 8; fun empty(): Branch = Twig() }
                }
                class Twig : Branch(0) { override fun size(): Int = 1; override fun visit() {} }
                class Sprout : Stump() { override fun visit() {} }
                data class Fruit(val name: String, var ripe: Boolean = false) : Node {
                    override val label: String get() = name
                    override fun size(): Int = 1
                }
                enum class Season(val warm: Boolean) { SUMMER(true), WINTER(false) { override fun rain() = true }; open fun rain() = false }
                object Orchard { val trees = 3; fun count() = trees }
                fun plant(n: Node) = n.size()
                """);
        // the Kotlin idioms, in a package of their own that uses nothing of the rest: null safety, suspend functions
        // and extension functions of a class and an interface of the package (the scope functions need the standard
        // library, which the fixture does not have)
        VfsTestUtil.createFile(src, "com/acme/idioms/Idioms.kt", """
                package com.acme.idioms
                interface Source { suspend fun read(): String? }
                class Reader(val source: Source?) {
                    suspend fun first(): Int = source!!.read()?.length ?: 0
                }
                fun Reader.size(): Int = 1
                fun Source?.name(): String = "source"
                """);
        // and the design idioms, in a file of their own: a when over a sealed interface and a lambda whose it hides
        // that of another, through a function of the file
        VfsTestUtil.createFile(src, "com/acme/idioms/Design.kt", """
                package com.acme.idioms
                sealed interface Event
                class Stop(val code: Int) : Event
                object Start : Event
                fun describe(e: Event): Int = when (e) { is Stop -> e.code; Start -> 0 }
                fun <T> T.apply2(block: (T) -> Int): Int = block(this)
                fun nested(r: Reader): Int = r.apply2 { it.apply2 { if (it.source == null) 0 else 1 } }
                """);
        // the design smells, in a package of their own that uses nothing of the rest: a type test, a mutable static
        // field, an empty catch, one that only logs and a rethrow that loses the cause
        VfsTestUtil.createFile(src, "com/acme/smells/Smells.java", """
                package com.acme.smells;
                public class Smells {
                    static int calls;
                    public String handle(Object o) {
                        try {
                            return o instanceof String s ? s : String.valueOf(o);
                        } catch (RuntimeException e) {
                            throw new IllegalStateException("failed");
                        }
                    }
                    public void quiet(Runnable r) {
                        try { r.run(); } catch (RuntimeException e) { }
                        try { r.run(); } catch (IllegalStateException e) { e.printStackTrace(); }
                    }
                }
                """);
        // and their Kotlin twins, in a class whose <init> row (the class itself) has counts other than the class row
        VfsTestUtil.createFile(src, "com/acme/smells/Guard.kt", """
                package com.acme.smells
                class Guard(val limit: Int) {
                    var hits = 0
                    init { try { check(limit) } catch (e: IllegalArgumentException) { } }
                    fun check(value: Int) { }
                    fun accept(o: Any): Boolean {
                        try { check(hits) } catch (e: IllegalStateException) { throw IllegalArgumentException("no") }
                        return o is String
                    }
                    companion object { var created = 0 }
                }
                """);
        VfsTestUtil.createFile(src, "com/acme/tree/Stump.java", """
                package com.acme.tree;
                public class Stump extends Branch { public Stump() { super(0); } @Override public int size() { return 0; } }
                """);
        // app, resource roots: one file each, belonging to no package
        VfsTestUtil.createFile(appResources, "app.yml", "name: app\nlevel: 1\n# comment\n");
        VfsTestUtil.createFile(appTestResources, "fixture.properties", "# sample\nkey=value\n");
        // app, tests
        VfsTestUtil.createFile(appTests, "org/junit/jupiter/api/Test.java", """
                package org.junit.jupiter.api;
                public @interface Test { }
                """);
        VfsTestUtil.createFile(appTests, "com/acme/core/CalcTest.java", """
                package com.acme.core;
                import org.junit.jupiter.api.Test;
                class CalcTest {
                    @Test void doubles() { assertEquals(4, Calc.twice(2)); Runnable r = () -> assertTrue(true); }
                    @Test void runs() { assertEquals(3, new Calc().run(1)); }
                    @Test void quiet() { }
                    static void assertEquals(int a, int b) { }
                    static void assertTrue(boolean b) { }
                }
                """);
        // Kotlin tests: the annotation is the only dependency, so that no row that exists changes
        VfsTestUtil.createFile(appTests, "com/acme/doc/DocumentedTest.kt", """
                package com.acme.doc
                import org.junit.jupiter.api.Test
                class DocumentedTest {
                    @Test fun doubles() { assertEquals(6, 3 * 2) }
                    fun assertEquals(a: Int, b: Int) {}
                }
                """);
        // lib, production
        VfsTestUtil.createFile(libSrc, "com/acme/lib/Util.java", """
                package com.acme.lib;
                /** Helpers. */
                public final class Util {
                    private Util() { }
                    public static void register(Plugin plugin) { }
                    public static double clamp(double v, double lo, double hi) { return Math.min(Math.max(v, lo), hi); }
                }
                """);
        VfsTestUtil.createFile(libSrc, "com/acme/lib/Plugin.java", """
                package com.acme.lib;
                public interface Plugin { void start(Util helper); }
                """);
        // lib, tests
        VfsTestUtil.createFile(libTests, "org/junit/Test.java", """
                package org.junit;
                public @interface Test { }
                """);
        VfsTestUtil.createFile(libTests, "com/acme/lib/UtilTest.java", """
                package com.acme.lib;
                class UtilTest {
                    @org.junit.Test public void clamps() { assertClamped(Util.clamp(5, 0, 3)); }
                    static void assertClamped(double d) { }
                }
                """);
        // docs: no Java files
        VfsTestUtil.createFile(docsSrc, "guide.txt", "one\ntwo\n\nthree\n");
        VfsTestUtil.createFile(docsSrc, "pom.xml", "<project>\n  <!-- empty -->\n</project>\n");
        VfsTestUtil.createFile(docsSrc, "messages.properties", "# labels\nok=OK\n");
    }

    public void testEveryValueMatchesGolden() throws IOException {
        addFixture();
        GoldenFiles.check("all-metric-values.txt", GoldenRun.lines(GoldenRun.calculateAll(getProject(), metrics())));
    }

    /**
     * Write actions that interrupt the steps of every metric, before and after their work, at their start, their
     * first Kotlin file and first other file or their first element, and their finish, change no value: each step
     * runs again and only its last attempt counts.
     */
    public void testWriteActionsDuringTheRunChangeNoValue() {
        addFixture();
        final String withoutWrites = GoldenRun.lines(GoldenRun.calculateAll(getProject(), metrics()));
        final Map<InterruptedMetric.Point, AtomicInteger> interruptions = InterruptedMetric.newCounts();
        final List<Metric> interrupted = metrics().stream()
                .<Metric>map(metric -> new InterruptedMetric(metric, getProject(), interruptions))
                .toList();
        final long modificationCount = PsiModificationTracker.getInstance(getProject()).getModificationCount();

        final String withWrites = GoldenRun.lines(GoldenRun.calculateAll(getProject(), interrupted));

        assertEquals(withoutWrites, withWrites);
        // every point was interrupted, by writes that PSI saw as changes
        for (InterruptedMetric.Point point : InterruptedMetric.Point.values()) {
            assertTrue(point + ": " + interruptions, interruptions.get(point).get() >= 2);
        }
        final long accumulators = metrics().stream()
                .filter(metric -> metric.createComputation() instanceof RunAccumulator)
                .count();
        assertEquals(2 * accumulators, interruptions.get(InterruptedMetric.Point.START).get());
        assertEquals(2 * accumulators, interruptions.get(InterruptedMetric.Point.FINISH).get());
        assertTrue(PsiModificationTracker.getInstance(getProject()).getModificationCount() > modificationCount);
    }

    private static List<Metric> metrics() {
        return CatalogTestSupport.builtInMetrics().stream()
                .sorted(Comparator.comparing(Metric::getId))
                .toList();
    }

    // the transitive counts, worked out by propagating bit sets over the components, against a breadth-first walk
    // per component, the algorithm they replaced, for every class and package of the fixture
    public void testTransitiveCountsMatchTheBreadthFirstWalk() {
        addFixture();

        final TransitiveCountCheck.Result result = TransitiveCountCheck.compare(getProject());

        assertEquals(List.of(), result.mismatches());
        assertTrue("classes: " + result.classes(), result.classes() >= 30);
        assertTrue("packages: " + result.packages(), result.packages() >= 10);
    }
}
