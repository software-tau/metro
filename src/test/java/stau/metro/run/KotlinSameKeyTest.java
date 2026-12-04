package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;

import java.io.IOException;
import java.util.List;

/// The Kotlin side of [SameQualifiedNameTest]: two Kotlin files with the same package and name, in two modules or in
/// two source roots (source sets) of one module, give two rows for each declaration they share, with a key that names
/// where each is; the declarations without a namesake keep their plain key, and the table adds up to the aggregates.
public class KotlinSameKeyTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String APP = LightProjectDescriptor.TEST_MODULE_NAME;
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    private VirtualFile libSrc;
    private VirtualFile appTests;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB + "_src");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            if (appTests != null) {
                PsiTestUtil.removeSourceRoot(getModule(), appTests);
            }
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private KtFile addAppFile(String path, String text) {
        return (KtFile) myFixture.addFileToProject(path, text);
    }

    private KtFile addFile(VirtualFile root, String path, String text) {
        final VirtualFile file = VfsTestUtil.createFile(root, path, text);
        final PsiFile psi = getPsiManager().findFile(file);
        assertInstanceOf(psi, KtFile.class);
        return (KtFile) psi;
    }

    private MetricsRun calculate() {
        return BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("p", MethodMetrics.LINES_OF_CODE, ClassMetrics.LINES_OF_CODE,
                        ClassMetrics.NUM_OPERATIONS_ADDED, ClassMetrics.NUM_DEPENDENCIES,
                        ProjectMetrics.NUM_METHODS),
                60_000);
    }

    public void testSameFileInTwoModulesHasARowPerModule() {
        final KtFile app = addAppFile("p/Extensions.kt", """
                package p

                fun platformName(): String = "app"

                fun onlyInApp() {
                }
                """);
        final KtFile lib = addFile(libSrc, "p/Extensions.kt", """
                package p

                fun platformName(): String {
                    return "lib"
                }

                fun onlyInLib() { }
                """);

        final MetricsRun run = calculate();

        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        final String appName = "p.ExtensionsKt.platformName() [" + APP + "]";
        final String libName = "p.ExtensionsKt.platformName() [" + LIB + "]";
        assertEquals(List.of("p.ExtensionsKt.onlyInApp()", "p.ExtensionsKt.onlyInLib()", libName, appName),
                List.of(methods.getMeasuredObjects()));
        assertEquals(1.0, methods.getValueForMetric(MethodMetrics.LINES_OF_CODE, appName));
        assertEquals(3.0, methods.getValueForMetric(MethodMetrics.LINES_OF_CODE, libName));
        assertSame(function(app, "platformName"), element(methods, appName));
        assertSame(function(lib, "platformName"), element(methods, libName));

        // the table has as many methods as the aggregates count
        final MetricsResult project = run.getResults(MetricLevel.PROJECT);
        assertEquals(4.0, project.getValueForMetric(ProjectMetrics.NUM_METHODS, project.getMeasuredObjects()[0]));
    }

    public void testSameClassInTwoModulesHasARowPerModule() {
        final KtFile app = addAppFile("p/Platform.kt", """
                package p

                class Platform {
                    fun name() = "app"
                }

                class OnlyInApp
                """);
        final KtFile lib = addFile(libSrc, "p/Platform.kt", """
                package p

                class Platform {
                    fun name() = "lib"
                    fun version() = 1
                }
                """);

        final MetricsRun run = calculate();

        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        final String appPlatform = "p.Platform [" + APP + "]";
        final String libPlatform = "p.Platform [" + LIB + "]";
        assertEquals(List.of("p.OnlyInApp", libPlatform, appPlatform), List.of(classes.getMeasuredObjects()));
        assertEquals(1.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, appPlatform));
        assertEquals(2.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, libPlatform));
        assertEquals(3.0, classes.getValueForMetric(ClassMetrics.LINES_OF_CODE, appPlatform));
        assertEquals(4.0, classes.getValueForMetric(ClassMetrics.LINES_OF_CODE, libPlatform));
        assertNotNull(classes.getValueForMetric(ClassMetrics.NUM_DEPENDENCIES, appPlatform));
        assertNotNull(classes.getValueForMetric(ClassMetrics.NUM_DEPENDENCIES, libPlatform));
        assertNull(classes.getValueForMetric(ClassMetrics.NUM_DEPENDENCIES, "p.Platform"));
        assertSame(aClass(app, "Platform"), element(classes, appPlatform));
        assertSame(aClass(lib, "Platform"), element(classes, libPlatform));

        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        final String appName = "p.Platform.name() [" + APP + "]";
        final String libName = "p.Platform.name() [" + LIB + "]";
        assertEquals(List.of(libName, appName, "p.Platform.version()"), List.of(methods.getMeasuredObjects()));
    }

    public void testSameFileInTwoSourceRootsOfAModuleNamesTheRoots() throws IOException {
        // two source sets of one module, as the main and test sources of a Gradle module are
        appTests = myFixture.getTempDirFixture().findOrCreateDir("tests");
        PsiTestUtil.addSourceRoot(getModule(), appTests, true);
        addAppFile("p/Platform.kt", "package p\n\nfun platformName() = \"main\"\n");
        addFile(appTests, "p/Platform.kt", """
                package p

                fun platformName(): String {
                    return "tests"
                }
                """);
        addFile(libSrc, "p/Platform.kt", "package p\n\nfun platformName() = \"lib\"\n");

        final MetricsResult methods = calculate().getResults(MetricLevel.METHOD);

        // the module is enough for the function of lib; the two of the test module also name their source root
        final String main = "p.PlatformKt.platformName() [" + APP + ", src]";
        final String tests = "p.PlatformKt.platformName() [" + APP + ", tests]";
        final String lib = "p.PlatformKt.platformName() [" + LIB + "]";
        assertEquals(List.of(lib, main, tests), List.of(methods.getMeasuredObjects()));
        assertEquals(1.0, methods.getValueForMetric(MethodMetrics.LINES_OF_CODE, main));
        assertEquals(3.0, methods.getValueForMetric(MethodMetrics.LINES_OF_CODE, tests));
        assertEquals(1.0, methods.getValueForMetric(MethodMetrics.LINES_OF_CODE, lib));
    }

    // The file class row of a file in two modules is qualified as any class row
    public void testSameFileClassInTwoModulesHasARowPerModule() {
        final KtFile app = addAppFile("p/Extensions.kt", "package p\n\nfun platformName(): String = \"app\"\n");
        final KtFile lib = addFile(libSrc, "p/Extensions.kt", """
                package p

                fun platformName(): String {
                    return "lib"
                }

                fun onlyInLib() { }
                """);

        final MetricsResult classes = calculate().getResults(MetricLevel.CLASS);

        final String appClass = "p.ExtensionsKt [" + APP + "]";
        final String libClass = "p.ExtensionsKt [" + LIB + "]";
        assertEquals(List.of(libClass, appClass), List.of(classes.getMeasuredObjects()));
        assertEquals(1.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, appClass));
        assertEquals(2.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, libClass));
        assertEquals(1.0, classes.getValueForMetric(ClassMetrics.LINES_OF_CODE, appClass));
        assertEquals(4.0, classes.getValueForMetric(ClassMetrics.LINES_OF_CODE, libClass));
        assertNotNull(classes.getValueForMetric(ClassMetrics.NUM_DEPENDENCIES, appClass));
        assertSame(app, element(classes, appClass));
        assertSame(lib, element(classes, libClass));
    }

    // The files of a multifile class share its name: each has a row of its own declarations, which the file tells
    // apart, and the dependencies of the whole class, which Java sees as one
    public void testTheFilesOfAMultifileClassHaveARowEach() {
        final String header = "@file:JvmName(\"Multi\")\n@file:JvmMultifileClass\npackage m\n\n";
        final KtFile first = addAppFile("m/First.kt", header + "fun one() = m.Used()\n\nclass Used\n");
        final KtFile second = addAppFile("m/Second.kt", header + "fun two() {}\n\nfun three() {}\n");

        final MetricsResult classes = calculate().getResults(MetricLevel.CLASS);

        final String firstClass = "m.Multi [" + APP + ", src, m/First.kt]";
        final String secondClass = "m.Multi [" + APP + ", src, m/Second.kt]";
        assertEquals(List.of(firstClass, secondClass, "m.Used"), List.of(classes.getMeasuredObjects()));
        assertEquals(1.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, firstClass));
        assertEquals(2.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, secondClass));
        assertEquals(1.0, classes.getValueForMetric(ClassMetrics.NUM_DEPENDENCIES, firstClass));
        assertEquals(1.0, classes.getValueForMetric(ClassMetrics.NUM_DEPENDENCIES, secondClass));
        assertSame(first, element(classes, firstClass));
        assertSame(second, element(classes, secondClass));

        // their functions keep the keys of their own files
        assertEquals(List.of("m.FirstKt.one()", "m.SecondKt.three()", "m.SecondKt.two()"),
                List.of(calculate().getResults(MetricLevel.METHOD).getMeasuredObjects()));
    }

    private static KtNamedFunction function(KtFile file, String name) {
        for (final var declaration : file.getDeclarations()) {
            if (declaration instanceof KtNamedFunction function && name.equals(function.getName())) {
                return function;
            }
        }
        throw new AssertionError("no function " + name);
    }

    private static KtClass aClass(KtFile file, String name) {
        for (final var declaration : file.getDeclarations()) {
            if (declaration instanceof KtClass found && name.equals(found.getName())) {
                return found;
            }
        }
        throw new AssertionError("no class " + name);
    }

    private static PsiElement element(MetricsResult results, String key) {
        return results.getElementForMeasuredObject(key);
    }
}
