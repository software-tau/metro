package stau.metro.metrics;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.jps.model.java.JavaResourceRootType;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The aggregation levels of a metric concept must agree: the packages of a module add up to the module, the modules
 * add up to the project, a recursive package row is the sum of the flat rows below it and the file types add up to the
 * project. Every concept with at least two of those levels is checked in one run over a small two-module project.
 * <p>
 * The fixture leaves out on purpose: module-info files, files outside every source root, {@code .kts} scripts and a
 * package split across modules. It has a resource root with one file in app and a test resource root with one file in
 * lib, which belong to no package: the concepts of {@code COUNT_RESOURCE_ROOT_FILES} (plain lines, source lines and
 * comments) count them at module and project level, so they differ from the sum of the packages by design (as do the
 * file counts of a real project) and are compared only between modules and project. Lines of production code, Lines of
 * test code and the test ratio do not count them, and they are checked against the packages.
 */
public class CrossLevelConsistencyTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String LIB_SRC = "lib_src";
    // package-internal and module-internal are different definitions: denominators add up, numerators only bound
    private static final Set<String> NUMERATOR_AT_MOST = Set.of("encapsulation-ratio");
    // these count every file of a module or project, including those of a resource root, which belong to no package
    private static final Set<String> COUNT_RESOURCE_ROOT_FILES = Set.of("lines-of-code-aggregate",
            "source-lines-of-code-aggregate", "comment-lines-of-code", "comment-ratio", "true-comment-ratio");
    private static final int EXPECTED_CONCEPTS = 53;
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    private final Map<String, Set<String>> packagesByModule = new HashMap<>();
    private VirtualFile appTests;
    private VirtualFile libSrc;
    private VirtualFile libTests;
    private VirtualFile appResources;
    private VirtualFile libTestResources;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    private Module lib() {
        return ModuleManager.getInstance(getProject()).findModuleByName(LIB);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB_SRC);
        appTests = myFixture.getTempDirFixture().findOrCreateDir("tests");
        PsiTestUtil.addSourceRoot(getModule(), appTests, true);
        libTests = VfsTestUtil.createDir(libSrc, "tests");
        PsiTestUtil.addSourceRoot(lib(), libTests, true);
        appResources = myFixture.getTempDirFixture().findOrCreateDir("resources");
        PsiTestUtil.addSourceRoot(getModule(), appResources, JavaResourceRootType.RESOURCE);
        libTestResources = VfsTestUtil.createDir(libSrc, "testResources");
        PsiTestUtil.addSourceRoot(lib(), libTestResources, JavaResourceRootType.TEST_RESOURCE);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            PsiTestUtil.removeSourceRoot(getModule(), appTests);
            PsiTestUtil.removeSourceRoot(lib(), libTests);
            PsiTestUtil.removeSourceRoot(getModule(), appResources);
            PsiTestUtil.removeSourceRoot(lib(), libTestResources);
            // the temp dir fixture only cleans temp:///src
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private void add(Module module, VirtualFile root, String path, String text) {
        VfsTestUtil.createFile(root, path, text);
        final int slash = path.lastIndexOf('/');
        packagesByModule.computeIfAbsent(module.getName(), k -> new HashSet<>())
                .add(slash < 0 ? "" : path.substring(0, slash).replace('/', '.'));
    }

    private void addFixture() {
        final Module app = getModule();
        final VirtualFile src = myFixture.getTempDirFixture().getFile("");
        // module "app": production
        add(app, src, "com/acme/core/Shape.java", """
                package com.acme.core;
                /** A shape. */
                public interface Shape { /** Area. */ double area(); }
                """);
        add(app, src, "com/acme/core/Circle.java", """
                package com.acme.core;
                public record Circle(double r) implements Shape {
                    public Circle { if (r < 0) throw new IllegalArgumentException(); } // checked
                    public double area() { return com.acme.lib.Util.clamp(r * r, 0, 100); }
                }
                """);
        add(app, src, "com/acme/core/Op.java", """
                package com.acme.core;
                /**
                 * Operations.
                 */
                public enum Op {
                    ADD { int apply(int a, int b) { return a + b; } },
                    SUB { int apply(int a, int b) { return a - b; } };
                    abstract int apply(int a, int b);
                    /* a */ /* b */
                    static String name(Op op) {
                        // TODO make this a field
                        return switch (op) { case ADD -> "add"; case SUB -> "sub"; };
                    }
                    static void run(Op op) { switch (op) { case ADD -> { } default -> { } } }
                }
                """);
        add(app, src, "com/acme/core/AbstractRepo.java", """
                package com.acme.core;
                import com.acme.core.internal.Registry;
                public abstract class AbstractRepo<T> {
                    /** The listener. */
                    Runnable listener = new Runnable() {
                        class Holder { int held; void hold() { } }
                        public void run() { }
                    };
                    int plain;
                    /** Each. */
                    void each() {
                        new Object() { class Step { void go() { } } };
                        class Local { int z; }
                        Runnable r = () -> Registry.size();
                    }
                    abstract T find(String key);
                }
                """);
        add(app, src, "com/acme/core/Marker.java", """
                package com.acme.core;
                public @interface Marker { }
                """);
        add(app, src, "com/acme/core/notes.xml", "<!-- notes -->\n<a>\n  <b/>\n</a>\n");
        add(app, src, "com/acme/core/help.html", "<html>\n<body>help</body>\n</html>\n");
        add(app, src, "com/acme/core/Kinds.kt", """
                package com.acme.core
                /** Kinds. */
                enum class Kinds { A, B }
                // TODO more
                fun label(k: Kinds) = when (k) { Kinds.A -> "a"; Kinds.B -> "b" }
                """);
        add(app, src, "com/acme/core/Trees.kt", """
                package com.acme.core
                interface KNode
                open class KTree : KNode
                class KLeaf : KTree()
                fun grow() { val n = object : KNode {} }
                """);
        add(app, src, "com/acme/core/Async.kt", """
                package com.acme.core
                interface KSource { suspend fun read(): Int }
                suspend fun load(s: KSource) = s.read()
                fun KNode.depth() = 0
                """);
        // the coroutine risks: minimal stubs of kotlinx.coroutines and a use of each (the fixture has no standard
        // library, so no lambda ends in an async)
        add(app, src, "kotlinx/coroutines/Coroutines.kt", """
                package kotlinx.coroutines
                interface Job
                interface Deferred<out T> : Job
                interface CoroutineScope
                object GlobalScope : CoroutineScope
                fun CoroutineScope.launch(block: CoroutineScope.() -> Unit): Job = TODO()
                fun <T> CoroutineScope.async(block: CoroutineScope.() -> T): Deferred<T> = TODO()
                fun <T> runBlocking(block: CoroutineScope.() -> T): T = TODO()
                """);
        add(app, src, "com/acme/core/Jobs.kt", """
                package com.acme.core
                import kotlinx.coroutines.*
                class Jobs(val scope: CoroutineScope) {
                    fun start() {
                        GlobalScope.launch { }
                        scope.async { 1 }
                        runBlocking { }
                    }
                }
                fun sync() = runBlocking { 2 }
                """);
        // public mutable state: a public var of a class and one at the top level
        add(app, src, "com/acme/core/Counter.kt", """
                package com.acme.core
                class Counter { var count = 0 }
                var hits = 0
                """);
        add(app, src, "com/acme/core/internal/Cache.java", """
                package com.acme.core.internal;
                class Cache { static class Entry { int key; } }
                """);
        add(app, src, "com/acme/core/internal/Registry.java", """
                package com.acme.core.internal;
                public class Registry { public static int size() { return new Cache().hashCode(); } }
                """);
        // a resource root is neither production nor test code and has no package: no package metric counts the file
        VfsTestUtil.createFile(appResources, "app.yml", "name: app\nlevel: 1\n# comment\nflag: true\n");
        // module "app": tests
        add(app, appTests, "org/junit/jupiter/api/Test.java", """
                package org.junit.jupiter.api;
                public @interface Test { }
                """);
        add(app, appTests, "com/acme/core/OpTest.java", """
                package com.acme.core;
                import org.junit.jupiter.api.Test;
                class OpTest {
                    @Test void adds() { assertEquals(3, Op.ADD.apply(1, 2)); Runnable r = () -> assertTrue(true); }
                    static void assertEquals(int a, int b) { }
                    static void assertTrue(boolean b) { }
                }
                """);
        add(app, appTests, "com/acme/core/JobsTest.kt", """
                package com.acme.core
                import kotlinx.coroutines.runBlocking
                class JobsTest { fun waits() = runBlocking { 1 } }
                """);
        add(app, appTests, "com/acme/it/FlowTest.java", """
                package com.acme.it;
                class FlowTest { }
                """);
        add(app, appTests, "com/acme/core/KindsTest.kt", """
                package com.acme.core
                import org.junit.jupiter.api.Test
                /** Tests of Kinds. */
                class KindsTest {
                    /** The cases. */
                    val cases = 2
                    /** Labels. */
                    @Test fun labels() { assertSame("a", label(Kinds.A)) }
                    fun assertSame(a: String, b: String) { }
                }
                """);
        // module "lib": production
        add(lib(), libSrc, "com/acme/lib/Util.java", """
                package com.acme.lib;
                /** Helpers. */
                public final class Util {
                    private Util() { }
                    public static double clamp(double v, double lo, double hi) {
                        return switch ((int) Math.signum(v - lo)) { case -1 -> lo; default -> { yield Math.min(v, hi); } };
                    }
                }
                """);
        add(lib(), libSrc, "com/acme/lib/spi/Plugin.java", """
                package com.acme.lib.spi;
                public interface Plugin { void start(); }
                """);
        add(lib(), libSrc, "com/acme/lib/spi/BasePlugin.java", """
                package com.acme.lib.spi;
                public abstract class BasePlugin implements Plugin {
                    /** Name. */
                    protected String name;
                }
                """);
        add(lib(), libSrc, "Main.java", """
                public class Main { public static void main(String[] args) { } }
                """);
        // module "lib": tests
        add(lib(), libTests, "org/junit/Test.java", """
                package org.junit;
                public @interface Test { }
                """);
        add(lib(), libTests, "com/acme/lib/UtilTest.java", """
                package com.acme.lib;
                class UtilTest {
                    @org.junit.Test public void clamps() { assertClamped(Util.clamp(5, 0, 3)); }
                    static void assertClamped(double d) { }
                }
                """);
        // a test resource root is not test code either: Lines of test code and the test ratio leave the file out
        VfsTestUtil.createFile(libTestResources, "data.properties", "# sample\nkey=value\nother=1\n");
    }

    private MetricsRun calculate(List<Metric> metrics) {
        return BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("probe", metrics), 60_000);
    }

    /** The metrics of one concept, by aggregation level. */
    private record Levels(MetricConcept concept, Metric flat, Metric recursive, Metric module, Metric project,
                          Metric fileType) {

        int aggregateLevels() {
            return (flat != null || recursive != null ? 1 : 0) + (module != null ? 1 : 0) + (project != null ? 1 : 0);
        }

        List<Metric> metrics() {
            final List<Metric> all = new ArrayList<>();
            for (Metric metric : new Metric[]{flat, recursive, module, project, fileType}) {
                if (metric != null) {
                    all.add(metric);
                }
            }
            return all;
        }

        boolean isCount() {
            return metrics().stream().allMatch(m -> m.getAggregation() == Aggregation.SUM);
        }

        // the highest value of the rows below: no sum of them is defined, only the highest of them
        boolean isHighest() {
            return metrics().stream().allMatch(m -> m.getAggregation() == Aggregation.NONE);
        }

        boolean isFraction() {
            return metrics().stream().allMatch(m -> m.getAggregation() == Aggregation.RATIO
                    || m.getAggregation() == Aggregation.AVERAGE);
        }

        String names() {
            final List<String> ids = new ArrayList<>();
            for (Metric metric : metrics()) {
                ids.add(metric.getId());
            }
            return String.join("/", ids);
        }
    }

    // Single-level concepts are excluded automatically (fewer than two of package, module and project): the Martin
    // package metrics (abstractness, afferent/efferent coupling, instability, distance), the dependency, cycle and
    // level-order package metrics, num-anonymous-classes and num-lambdas (package only), the MOOD factors and
    // coupling-factor, num-packages, num-modules (project only) and every method, class and interface concept.
    // Score types never appear at two aggregate levels; if one does, the relation guard fails. The maxima do (the
    // highest cognitive complexity) and relate by taking the highest value of the rows below.
    private static List<Levels> multiLevelConcepts() {
        final Map<String, Metric> builtIn = new HashMap<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            builtIn.put(metric.getId(), metric);
        }
        final List<Levels> result = new ArrayList<>();
        final List<String> problems = new ArrayList<>();
        for (MetricConcept concept : MetricCatalog.getInstance().concepts()) {
            final Metric[] slots = new Metric[5];
            for (String id : concept.metricIds()) {
                final Metric metric = builtIn.get(id);
                if (metric == null) {
                    problems.add(concept.id() + ": unknown metric " + id);
                    continue;
                }
                final boolean recursive = metric.isRecursive();
                final int slot = switch (metric.getLevel()) {
                    case PACKAGE -> recursive ? 1 : 0;
                    case MODULE -> 2;
                    case PROJECT -> 3;
                    case FILE_TYPE -> 4;
                    default -> -1;
                };
                if (slot < 0) {
                    continue;
                }
                if (slots[slot] != null) {
                    problems.add(concept.id() + ": " + slots[slot].getId() + " and " + id + " are at the same level");
                }
                slots[slot] = metric;
            }
            final Levels levels = new Levels(concept, slots[0], slots[1], slots[2], slots[3], slots[4]);
            if (levels.aggregateLevels() >= 2) {
                result.add(levels);
            }
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
        return result;
    }

    public void testEveryMultiLevelConceptHasARelation() {
        final List<Levels> concepts = multiLevelConcepts();
        // the investigation counted 43 by hand; the catalog gives this number. Update it deliberately when a concept
        // with several levels is added or removed.
        assertEquals(EXPECTED_CONCEPTS, concepts.size());
        final List<String> offenders = new ArrayList<>();
        for (Levels c : concepts) {
            if (!c.isCount() && !c.isFraction() && !c.isHighest() && !NUMERATOR_AT_MOST.contains(c.concept().id())) {
                offenders.add(c.concept().id() + " [" + c.names() + "]: no relation between its levels is defined"
                        + " here, add one to CrossLevelConsistencyTest");
            }
        }
        assertTrue(String.join("\n", offenders), offenders.isEmpty());
    }

    public void testAggregatesAddUpFromPackagesToModulesToProject() {
        addFixture();
        final List<Levels> concepts = multiLevelConcepts();
        final Metric modules = ProjectMetrics.NUM_MODULES_IN_PROJECT;
        final Set<Metric> metrics = new LinkedHashSet<>();
        for (Levels c : concepts) {
            metrics.addAll(c.metrics());
        }
        metrics.add(modules);
        final MetricsRun run = calculate(new ArrayList<>(metrics));

        final List<String> failures = new ArrayList<>();
        for (Levels c : concepts) {
            for (int part : c.isFraction() ? new int[]{0, 1} : new int[]{0}) {
                checkPart(run, c, part, failures);
            }
            checkNotVacuous(run, c, failures);
        }
        final Double numModules = run.getResults(MetricLevel.PROJECT)
                .getValueForMetric(modules, "project");
        assertEquals("modules traversed", Double.valueOf(2.0), numModules);
        assertTrue(failures.size() + " inconsistencies:\n" + String.join("\n", failures), failures.isEmpty());
    }

    private void checkNotVacuous(MetricsRun run, Levels c, List<String> failures) {
        final Metric top = c.project() != null ? c.project() : c.module();
        final double numerator = sum(run, c, top, key -> true, 0);
        if (!(numerator > 0)) {
            failures.add(c.concept().id() + " [" + top.getId() + "]: the fixture gives it a numerator of " + numerator
                    + ", so the relations of this concept prove nothing");
        }
    }

    private void checkPart(MetricsRun run, Levels c, int part, List<String> failures) {
        final String what = part == 0 ? "numerator" : "denominator";
        final boolean atMost = part == 0 && NUMERATOR_AT_MOST.contains(c.concept().id());
        final Metric flat = c.flat();
        final Metric module = c.module();
        final Metric project = c.project();

        final boolean packagesCoverEveryFile = !COUNT_RESOURCE_ROOT_FILES.contains(c.concept().id());
        if (flat != null && module != null && packagesCoverEveryFile) {
            for (Module m : ModuleManager.getInstance(getProject()).getModules()) {
                final Set<String> packages = packagesByModule.getOrDefault(m.getName(), Set.of());
                compare(c, flat, module, what, "Σ package of " + m.getName(),
                        sum(run, c, flat, packages::contains, part), "module " + m.getName(),
                        sum(run, c, module, m.getName()::equals, part), atMost, failures);
            }
        }
        if (flat != null && project != null && packagesCoverEveryFile) {
            compare(c, flat, project, what, "Σ package", sum(run, c, flat, k -> true, part), "project",
                    sum(run, c, project, k -> true, part), atMost, failures);
        }
        if (module != null && project != null) {
            compare(c, module, project, what, "Σ module", sum(run, c, module, k -> true, part), "project",
                    sum(run, c, project, k -> true, part), atMost, failures);
        }
        if (c.fileType() != null && project != null) {
            compare(c, c.fileType(), project, what, "Σ file type", sum(run, c, c.fileType(), k -> true, part), "project",
                    sum(run, c, project, k -> true, part), atMost, failures);
        }
        if (c.recursive() != null && flat != null) {
            checkRecursive(run, c, part, what, failures);
        }
    }

    // rec(R) = Σ flat(Q) over Q = R or Q below R; the default package has no descendants. R is every recursive row
    // and every flat row with all its ancestors; a missing recursive row counts as 0, so it fails if its subtree has
    // lines.
    private void checkRecursive(MetricsRun run, Levels c, int part, String what, List<String> failures) {
        final MetricsResult result = run.getResults(MetricLevel.PACKAGE);
        final Set<String> roots = new LinkedHashSet<>();
        for (String key : result.getMeasuredObjects()) {
            if (result.getFractionForMetric(c.recursive(), key) != null) {
                roots.add(key);
            }
            if (result.getFractionForMetric(c.flat(), key) != null) {
                String name = key;
                roots.add(name);
                while (name.contains(".")) {
                    name = name.substring(0, name.lastIndexOf('.'));
                    roots.add(name);
                }
            }
        }
        for (String root : roots) {
            final Predicate<String> below = key -> key.equals(root) || (!root.isEmpty() && key.startsWith(root + "."));
            compare(c, c.flat(), c.recursive(), what, "Σ flat package at or below '" + root + "'",
                    sum(run, c, c.flat(), below, part), "recursive package '" + root + "'",
                    sum(run, c, c.recursive(), root::equals, part), false, failures);
        }
    }

    private static void compare(Levels c, Metric left, Metric right, String what, String leftName, double leftValue,
                                String rightName, double rightValue, boolean atMost, List<String> failures) {
        final boolean ok = atMost ? leftValue <= rightValue + 1e-9 : Math.abs(leftValue - rightValue) < 1e-9;
        if (!ok) {
            failures.add(c.concept().id() + " [" + left.getId() + "/" + right.getId() + "]: " + what + " "
                    + leftName + " = " + leftValue + (atMost ? " exceeds " : " but ") + rightName + " = "
                    + rightValue);
        }
    }

    // a missing row counts as 0; the rows of a concept of the highest value are combined by taking the highest, those
    // of any other by adding them up
    private static double sum(MetricsRun run, Levels c, Metric metric, Predicate<String> measured, int part) {
        final MetricsResult result = run.getResults(metric.getLevel());
        double total = 0;
        for (String key : result.getMeasuredObjects()) {
            if (!measured.test(key)) {
                continue;
            }
            final MetricsResult.Fraction fraction = result.getFractionForMetric(metric, key);
            if (fraction != null) {
                final double value = part == 0 ? fraction.numerator() : fraction.denominator();
                total = c.isHighest() ? Math.max(total, value) : total + value;
            }
        }
        return total;
    }
}
