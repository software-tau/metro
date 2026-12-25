package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.codeInsight.daemon.ProblemHighlightFilter;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricProvider;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.run.TraversedFiles;
import stau.metro.settings.RunSettings;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.SharedRunSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The Kotlin scripts (`.kts`), measured when the settings ask for it (**Measure Kotlin scripts**, and **Include Gradle
/// scripts** for `*.gradle.kts`): the declarations of the body of a script are its top-level ones, its statements are
/// code of the class that Java sees for it (named after the file: `p.Tool` for `p/tool.kts`, `Build_gradle` for
/// `build.gradle.kts`), which is its file class row, and its classes are nested in that class. A script has no classes
/// that Java sees, so the metrics computed on them leave it out ([KotlinJavaView]).
public class KotlinScriptsTest extends MetricTestCase {

    private static final String TOOL = """
            package p

            val base = 2

            fun twice(x: Int): Int = if (x > 0) x * base else 0

            class Helper {
                fun help() = twice(1)
            }

            println(twice(3))
            """;

    private PsiFile tool;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        KotlinFixtures.measure(getTestRootDisposable(), true, false, false);
        tool = myFixture.addFileToProject("scripts/p/tool.kts", TOOL);
    }

    @Override
    protected void tearDown() throws Exception {
        tool = null;
        super.tearDown();
    }

    private Map<String, Double> values(Metric metric, PsiFile... files) {
        return calculate(metric, List.of(files));
    }

    public void testTheFunctionsOfAScriptAreMethodsOfItsClass() {
        assertEquals(Map.of("p.Tool.twice(Int)", 1.0, "p.Tool.Helper.help()", 1.0),
                values(MethodMetrics.LINES_OF_CODE, tool));
        assertEquals(Map.of("p.Tool.twice(Int)", 2.0, "p.Tool.Helper.help()", 1.0),
                values(MethodMetrics.CYCLOMATIC_COMPLEXITY, tool));
    }

    // The class of the script is its file class row, with its property, its function and its statement
    public void testTheScriptHasTheFileClassRowAndItsClassesAreNestedInIt() {
        assertEquals(Set.of("p.Tool", "p.Tool.Helper"), values(ClassMetrics.LINES_OF_CODE, tool).keySet());
        assertEquals(2.0, values(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, tool).get("p.Tool"));
        assertEquals(1.0, values(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, tool).get("p.Tool.Helper"));
        // println and twice in the statement; twice in help()
        assertEquals(Map.of("p.Tool", 2.0, "p.Tool.Helper", 1.0), values(ClassMetrics.MESSAGE_PASSING_COUPLING, tool));
        // as for the file class of a file, the class of the script is not counted; Helper is nested in it
        assertEquals(Map.of("p", 1.0), values(PackageMetrics.NUM_CLASSES, tool));
        assertEquals(Map.of("p", 0.0), values(PackageMetrics.NUM_TOP_LEVEL_CLASSES, tool));
        assertEquals(Map.of("p", 2.0), values(PackageMetrics.NUM_METHODS, tool));
    }

    public void testAScriptWithOnlyStatementsHasTheFileClassRow() {
        final PsiFile statements = myFixture.addFileToProject("scripts/q/report.main.kts",
                "package q\n\nprintln(\"a\")\nprintln(\"b\")\n");
        assertEquals(Set.of("q.Report_main"), values(ClassMetrics.LINES_OF_CODE, statements).keySet());
        assertEquals(Map.of(), values(MethodMetrics.LINES_OF_CODE, statements));
    }

    // `val (a, b) = ...` is code of the class of the script, as `val a = ...` is
    public void testADestructuringDeclarationIsCodeOfTheScript() {
        final PsiFile script = myFixture.addFileToProject("scripts/q/duo.kts", """
                package q

                val (a, b) = twice(object : Runnable {
                    override fun run() {}
                })
                """);
        assertEquals(Map.of("q.Duo", 3.0), values(ClassMetrics.LINES_OF_CODE, script));
        assertEquals(Map.of("q.Duo$1.run()", 1.0), values(MethodMetrics.LINES_OF_CODE, script));
        final PsiFile mixed = myFixture.addFileToProject("scripts/q/mixed.kts", """
                package q

                data class Two(val x: Int, val y: Int)
                println("a")
                val (a, b) = Two(1, 2)
                """);
        assertEquals(2.0, values(ClassMetrics.LINES_OF_CODE, mixed).get("q.Mixed"));
        // the constructor of Two; println does not resolve without the standard library
        assertEquals(1.0, values(ClassMetrics.RESPONSE_FOR_CLASS, mixed).get("q.Mixed"));
    }

    // Java sees no class for a script: the metrics computed on those classes leave it out, without failing
    public void testTheMetricsOfTheJavaViewHaveNoValueForAScript() {
        assertEquals(Map.of(), values(ClassMetrics.COUPLING_BETWEEN_OBJECTS, tool));
        assertEquals(Map.of(), values(ClassMetrics.CLASS_SIZE_OPERATIONS, tool));
        assertEquals(Map.of(), values(ClassMetrics.DEPTH_OF_INHERITANCE, tool));
        assertEquals(Map.of(), values(ClassMetrics.ACCESS_TO_FOREIGN_DATA, tool));
        assertEquals(Map.of(), values(MethodMetrics.NUM_TIMES_CALLED, tool));
    }

    public void testAGradleScriptNeedsItsOwnOption() {
        final PsiFile gradle = myFixture.addFileToProject("build.gradle.kts", "fun version() = \"1.0\"\n");
        assertEquals(Map.of(), values(MethodMetrics.LINES_OF_CODE, gradle));
        KotlinFixtures.measure(getTestRootDisposable(), true, true, false);
        assertEquals(Map.of("Build_gradle.version()", 1.0), values(MethodMetrics.LINES_OF_CODE, gradle));
        assertEquals(Set.of("Build_gradle"), values(ClassMetrics.LINES_OF_CODE, gradle).keySet());
    }

    // MTR-164: the Gradle scripts of the settings the project shares go before those of the IDE, both ways
    public void testTheSettingsOfTheProjectDecideWhetherARunMeasuresAGradleScript() {
        final PsiFile gradle = myFixture.addFileToProject("build.gradle.kts", "fun version() = \"1.0\"\n");
        SharedRunSettings.share(getProject(), new RunSettings(false, true, true, false), getTestRootDisposable());
        assertEquals(Map.of("Build_gradle.version()", 1.0), values(MethodMetrics.LINES_OF_CODE, gradle));

        KotlinFixtures.measure(getTestRootDisposable(), true, true, false);
        SharedRunSettings.share(getProject(), new RunSettings(false, true, false, false), getTestRootDisposable());
        assertEquals(Map.of(), values(MethodMetrics.LINES_OF_CODE, gradle));
        assertEquals(Map.of("p.Tool.twice(Int)", 1.0, "p.Tool.Helper.help()", 1.0),
                values(MethodMetrics.LINES_OF_CODE, tool));
    }

    public void testWithoutTheOptionAScriptHasNoRows() {
        KotlinFixtures.measure(getTestRootDisposable(), false, false, false);
        assertEquals(Map.of(), values(MethodMetrics.LINES_OF_CODE, tool));
        assertEquals(Map.of(), values(ClassMetrics.LINES_OF_CODE, tool));
        assertEquals(Map.of(), values(PackageMetrics.NUM_CLASSES, tool));
        assertEquals(Map.of(), values(PackageMetrics.NUM_METHODS, tool));
    }

    // A file of the JVM beside the script
    private PsiFile kotlin() {
        return myFixture.addFileToProject("p/K.kt", "package p\n\nfun k() = 1\n");
    }

    public void testTheKotlinFileCountsCountAMeasuredScript() {
        final PsiFile kotlin = kotlin();
        final String module = getModule().getName();
        assertEquals(Map.of("project", 2.0), values(KotlinMetrics.NUM_KOTLIN_FILES_PROJECT, tool, kotlin));
        assertEquals(Map.of(module, 2.0), values(KotlinMetrics.NUM_KOTLIN_FILES_MODULE, tool, kotlin));
        KotlinFixtures.measure(getTestRootDisposable(), false, false, false);
        assertEquals(Map.of("project", 1.0), values(KotlinMetrics.NUM_KOTLIN_FILES_PROJECT, tool, kotlin));
        assertEquals(Map.of(module, 1.0), values(KotlinMetrics.NUM_KOTLIN_FILES_MODULE, tool, kotlin));
    }

    // In a light test a script has no script configuration, so the IDE does not analyse it and the scope leaves it
    // out: the run lists it anyway when the settings measure scripts
    public void testARunTraversesAMeasuredScriptThatTheIdeDoesNotAnalyse() {
        final PsiFile kotlin = kotlin();
        assertFalse(ProblemHighlightFilter.shouldProcessFileInBatch(tool));
        assertTrue(TraversedFiles.isTraversable(tool));
        final List<VirtualFile> files = TraversedFiles.list(new AnalysisScope(getProject()));
        assertTrue(files.toString(), files.containsAll(List.of(tool.getVirtualFile(), kotlin.getVirtualFile())));

        KotlinFixtures.measure(getTestRootDisposable(), false, false, false);
        assertFalse(TraversedFiles.isTraversable(tool));
        assertFalse(TraversedFiles.list(new AnalysisScope(getProject())).contains(tool.getVirtualFile()));
    }

    // MTR-164: the settings the project shares in .idea/stau-metro-run.xml go before those of the IDE, both ways
    public void testTheSettingsOfTheProjectDecideWhetherARunMeasuresAScript() {
        final PsiFile kotlin = kotlin();
        SharedRunSettings.share(getProject(), RunSettings.DEFAULT, getTestRootDisposable());
        assertFalse(TraversedFiles.isTraversable(tool));
        assertFalse(TraversedFiles.list(new AnalysisScope(getProject())).contains(tool.getVirtualFile()));
        assertEquals(Map.of(), values(MethodMetrics.LINES_OF_CODE, tool));

        KotlinFixtures.measure(getTestRootDisposable(), false, false, false);
        SharedRunSettings.share(getProject(), new RunSettings(false, true, false, false), getTestRootDisposable());
        assertTrue(TraversedFiles.isTraversable(tool));
        final List<VirtualFile> files = TraversedFiles.list(new AnalysisScope(getProject()));
        assertTrue(files.toString(), files.containsAll(List.of(tool.getVirtualFile(), kotlin.getVirtualFile())));
        assertEquals(Map.of("p.Tool.twice(Int)", 1.0, "p.Tool.Helper.help()", 1.0),
                values(MethodMetrics.LINES_OF_CODE, tool));
    }

    // A scope of some files lists only the measured scripts among them
    public void testARunOverSomeFilesTraversesOnlyTheScriptsAmongThem() {
        final PsiFile other = myFixture.addFileToProject("scripts/other.kts", "fun o() = 1\n");
        final PsiFile kotlin = kotlin();
        final List<VirtualFile> files = TraversedFiles.list(scopeOf(List.of(tool, kotlin)));
        assertTrue(files.toString(), files.contains(tool.getVirtualFile()));
        assertFalse(files.toString(), files.contains(other.getVirtualFile()));
    }

    // A run of every metric over a project with a script, with Gradle scripts too: none fails, and the metrics computed
    // on the classes that Java sees have no value for the rows of the scripts
    public void testARunOfEveryMetricOverScripts() {
        KotlinFixtures.measure(getTestRootDisposable(), true, true, false);
        myFixture.addFileToProject("build.gradle.kts", """
                plugins {
                    java
                }

                fun version() = "1.0"

                tasks.register("hello") {
                    doLast { println("Hello " + version()) }
                }
                """);
        kotlin();
        final List<Metric> metrics = new ArrayList<>();
        for (MetricProvider provider : MetricProvider.EXTENSION_POINT_NAME.getExtensionList()) {
            metrics.addAll(provider.getMetrics());
        }
        final MetricsRun run = BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("scripts", metrics), 120_000);
        assertEmpty(run.getFailedMetrics());
        assertEmpty(run.getPartialMetrics());
        assertTrue(List.of(run.getResults(MetricLevel.CLASS).getMeasuredObjects())
                .containsAll(List.of("p.Tool", "p.Tool.Helper", "Build_gradle", "p.KKt")));
        for (Metric metric : metrics) {
            final Set<String> keys = run.getResults(metric.getLevel()).getValuesByElement(metric).keySet();
            for (String key : keys) {
                if (KotlinJavaView.needs(metric) && (key.startsWith("p.Tool") || key.startsWith("Build_gradle"))) {
                    fail(metric.getId() + " needs the Java view but has a value for " + key);
                }
            }
        }
        assertEquals(1.0, run.getResults(MetricLevel.METHOD)
                .getValueForMetric(MethodMetrics.LINES_OF_CODE, "Build_gradle.version()"));
    }

    public void testTheProjectCountsTheClassesOfTheScript() {
        assertEquals(Map.of("project", 1.0), values(ProjectMetrics.NUM_CLASSES, tool));
    }
}
