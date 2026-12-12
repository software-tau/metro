package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.VfsTestUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.platform.CommonPlatforms;
import org.jetbrains.kotlin.platform.konan.NativePlatforms;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricProvider;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.RunSettings;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.SharedRunSettings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A multiplatform project, simulated as the import of a Gradle project leaves it: a module for each source set, here
/// `shared.commonMain` (common), `shared.iosMain` (native) and the test module, of the JVM, in the place of
/// `shared.jvmMain`. By default only the Kotlin of the JVM is measured; with **Measure Kotlin of other platforms** the
/// other source sets have their rows too, told apart by the run as any two declarations with one key (an `expect
/// class` and its `actual` ones): with the module, which is the source set. Java sees no classes for the Kotlin of
/// other platforms, so the metrics computed on them have no value for it ([KotlinJavaView]); the rest have the values
/// they have for the JVM.
public class KotlinMultiplatformTest extends MetricTestCase {

    private static final String COMMON = "shared.commonMain";
    private static final String IOS = "shared.iosMain";
    private static final String JVM = LightProjectDescriptor.TEST_MODULE_NAME;
    private static final LightProjectDescriptor SOURCE_SETS = new ExtraModulesDescriptor(COMMON, IOS);

    private VirtualFile commonSrc;
    private VirtualFile iosSrc;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return SOURCE_SETS;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        commonSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + COMMON + "_src");
        iosSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + IOS + "_src");
        KotlinPlatforms.declare(module(COMMON), CommonPlatforms.INSTANCE.getDefaultCommonPlatform());
        KotlinPlatforms.declare(module(IOS), NativePlatforms.INSTANCE.getUnspecifiedNativePlatform());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ExtraModulesDescriptor.deleteChildren(this, commonSrc, iosSrc);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            commonSrc = null;
            iosSrc = null;
            super.tearDown();
        }
    }

    private Module module(String name) {
        final Module module = ModuleManager.getInstance(getProject()).findModuleByName(name);
        assertNotNull(name, module);
        return module;
    }

    private void addSourceSets() {
        VfsTestUtil.createFile(commonSrc, "p/Platform.kt", """
                package p

                expect class Platform {
                    fun name(): String
                }

                class Greeting(private val platform: Platform) {
                    fun greet(): String = "Hello, " + platform.name()
                }
                """);
        myFixture.addFileToProject("p/Platform.kt", """
                package p

                actual class Platform {
                    actual fun name(): String = "JVM"
                }
                """);
        VfsTestUtil.createFile(iosSrc, "p/Platform.kt", """
                package p

                actual class Platform {
                    actual fun name(): String {
                        val device = "iPhone"
                        return "iOS on " + device
                    }
                }
                """);
    }

    private MetricsRun run(Metric... metrics) {
        return run(List.of(metrics));
    }

    private MetricsRun run(List<Metric> metrics) {
        final MetricsRun run = BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("multiplatform", metrics), 120_000);
        assertEmpty(run.getFailedMetrics());
        assertEmpty(run.getPartialMetrics());
        return run;
    }

    public void testByDefaultOnlyTheKotlinOfTheJvmHasRows() {
        addSourceSets();
        final MetricsRun run = run(MethodMetrics.LINES_OF_CODE, ClassMetrics.LINES_OF_CODE, ProjectMetrics.NUM_CLASSES);
        assertEquals(List.of("p.Platform.name()"),
                List.of(run.getResults(MetricLevel.METHOD).getMeasuredObjects()));
        assertEquals(List.of("p.Platform"), List.of(run.getResults(MetricLevel.CLASS).getMeasuredObjects()));
        assertEquals(Map.of("project", 1.0),
                run.getResults(MetricLevel.PROJECT).getValuesByElement(ProjectMetrics.NUM_CLASSES));
    }

    // MTR-164: the settings the project shares in .idea/stau-metro-run.xml go before those of the IDE, both ways
    public void testTheSettingsOfTheProjectDecideWhetherARunMeasuresOtherPlatforms() {
        addSourceSets();
        SharedRunSettings.share(getProject(), new RunSettings(false, false, false, true), getTestRootDisposable());
        assertEquals(Set.of("p.Platform [" + COMMON + "]", "p.Platform [" + JVM + "]", "p.Platform [" + IOS + "]",
                "p.Greeting"), Set.of(run(ClassMetrics.LINES_OF_CODE).getResults(MetricLevel.CLASS)
                .getMeasuredObjects()));

        KotlinFixtures.measure(getTestRootDisposable(), false, false, true);
        SharedRunSettings.share(getProject(), RunSettings.DEFAULT, getTestRootDisposable());
        assertEquals(List.of("p.Platform"),
                List.of(run(ClassMetrics.LINES_OF_CODE).getResults(MetricLevel.CLASS).getMeasuredObjects()));
    }

    public void testEachSourceSetHasItsRowsWhenTheSettingsMeasureOtherPlatforms() {
        KotlinFixtures.measure(getTestRootDisposable(), false, false, true);
        addSourceSets();
        final MetricsRun run = run(MethodMetrics.LINES_OF_CODE, ClassMetrics.LINES_OF_CODE,
                ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, ClassMetrics.COUPLING_BETWEEN_OBJECTS,
                ProjectMetrics.NUM_CLASSES);

        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        assertEquals(Map.of("p.Greeting.<init>(Platform)", 1.0, "p.Greeting.greet()", 1.0,
                        "p.Platform.name() [" + COMMON + "]", 1.0,
                        "p.Platform.name() [" + JVM + "]", 1.0, "p.Platform.name() [" + IOS + "]", 4.0),
                methods.getValuesByElement(MethodMetrics.LINES_OF_CODE));

        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        final String common = "p.Platform [" + COMMON + "]";
        final String jvm = "p.Platform [" + JVM + "]";
        final String ios = "p.Platform [" + IOS + "]";
        assertEquals(Set.of("p.Greeting", common, jvm, ios), Set.of(classes.getMeasuredObjects()));
        // the function of the expect class has no body, as an abstract one
        assertEquals(Map.of("p.Greeting", 2.0, common, 0.0, jvm, 1.0, ios, 1.0),
                classes.getValuesByElement(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY));
        // the coupling is computed on the classes that Java sees, which only the JVM has
        assertEquals(Map.of(jvm, 0.0), classes.getValuesByElement(ClassMetrics.COUPLING_BETWEEN_OBJECTS));

        assertEquals(Map.of("project", 4.0),
                run.getResults(MetricLevel.PROJECT).getValuesByElement(ProjectMetrics.NUM_CLASSES));
    }

    private static final String SHAPES = """
            package p

            interface Shape {
                fun area(): Double
            }

            abstract class Base(val name: String) : Shape {
                protected var count = 0
                open fun describe(): String = name + area()
            }

            class Square(private val side: Double) : Base("square") {
                override fun area(): Double = side * side
                fun grow(by: Double): Square {
                    count++
                    return if (by > 0) Square(side + by) else this
                }
                companion object {
                    fun unit() = Square(1.0)
                }
            }

            object Registry {
                private var first: Shape? = null
                fun add(shape: Shape) { if (first == null) first = shape }
                fun total(): Double = first?.area() ?: 0.0
            }

            fun largest(a: Shape, b: Shape): Shape = if (a.area() > b.area()) a else b

            val defaultShape: Shape = Square.unit()
            """;

    private static List<Metric> allMetrics() {
        final List<Metric> metrics = new ArrayList<>();
        for (MetricProvider provider : MetricProvider.EXTENSION_POINT_NAME.getExtensionList()) {
            metrics.addAll(provider.getMetrics());
        }
        return metrics;
    }

    private static Map<Metric, Map<String, Double>> valuesOf(MetricsRun run, List<Metric> metrics) {
        final Map<Metric, Map<String, Double>> values = new LinkedHashMap<>();
        for (Metric metric : metrics) {
            values.put(metric, run.getResults(metric.getLevel()).getValuesByElement(metric));
        }
        return values;
    }

    // Every metric, over the same code in a module of the JVM and then in a common one: the metrics that do not need
    // the classes that Java sees give the same values, and those that need them none (but the zero of the project and
    // the module, which have a row whatever they hold), without failing
    public void testTheSameCodeInACommonModuleHasTheValuesOfTheJvmButThoseOfTheJavaView() {
        myFixture.addFileToProject("p/Shapes.kt", SHAPES);
        final List<Metric> metrics = allMetrics();
        final Map<Metric, Map<String, Double>> ofTheJvm = valuesOf(run(metrics), metrics);
        KotlinFixtures.measure(getTestRootDisposable(), false, false, true);
        KotlinPlatforms.declare(getModule(), CommonPlatforms.INSTANCE.getDefaultCommonPlatform());
        final Map<Metric, Map<String, Double>> ofCommon = valuesOf(run(metrics), metrics);

        final List<String> wrong = new ArrayList<>();
        int compared = 0;
        for (Metric metric : metrics) {
            final Map<String, Double> jvm = ofTheJvm.get(metric);
            final Map<String, Double> common = ofCommon.get(metric);
            if (!KotlinJavaView.needs(metric)) {
                if (!common.equals(jvm)) {
                    wrong.add(metric.getId() + ": " + jvm + " on the JVM, " + common + " in common");
                }
                compared += jvm.isEmpty() ? 0 : 1;
            } else if (!Set.of("project", JVM).containsAll(common.keySet())
                    || common.values().stream().anyMatch(value -> value != 0.0)) {
                wrong.add(metric.getId() + " needs the Java view but has " + common + " in common");
            }
        }
        assertEmpty(wrong);
        assertTrue(String.valueOf(compared), compared > 100);
    }
}
