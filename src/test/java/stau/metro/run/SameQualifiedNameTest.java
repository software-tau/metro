package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RunContext;
import stau.metro.export.CSVExporter;
import stau.metro.export.Exporter;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;
import stau.metro.testutil.TestMetric;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// Two classes with the same qualified name, in two modules or in two source roots of one module, each get a row of
/// their own, with a key that names where they are; the other rows keep their plain key.
public class SameQualifiedNameTest extends LightJavaCodeInsightFixtureTestCase {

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

    private PsiClass addAppClass(String text) {
        return ((PsiJavaFile) myFixture.addFileToProject("com/acme/Util.java", text)).getClasses()[0];
    }

    private PsiClass addClass(VirtualFile root, String text) {
        final VirtualFile file = VfsTestUtil.createFile(root, "com/acme/Util.java", text);
        return ((PsiJavaFile) getPsiManager().findFile(file)).getClasses()[0];
    }

    private MetricsRun calculate() {
        return BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("p", ClassMetrics.NUM_OPERATIONS_ADDED, MethodMetrics.LINES_OF_CODE),
                60_000);
    }

    public void testSameClassInTwoModulesHasARowPerModule() {
        final PsiClass app = addAppClass("package com.acme; public class Util { void a() { } }");
        final PsiClass lib = addClass(libSrc, """
                package com.acme;
                public class Util {
                    void a() {
                    }
                    void b() { }
                }
                """);
        myFixture.addFileToProject("com/acme/Other.java", "package com.acme; class Other { void c() { } }");

        final MetricsRun run = calculate();

        final MetricsResult classes = run.getResults(MetricLevel.CLASS);
        final String appUtil = "com.acme.Util [" + APP + "]";
        final String libUtil = "com.acme.Util [" + LIB + "]";
        assertEquals(List.of("com.acme.Other", libUtil, appUtil), List.of(classes.getMeasuredObjects()));
        assertEquals(1.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, appUtil));
        assertEquals(2.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, libUtil));
        assertSame(app, element(classes, appUtil));
        assertSame(lib, element(classes, libUtil));

        // a() is in both classes, b() only in the one of lib, c() in a class that does not clash
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        final String appA = "com.acme.Util.a() [" + APP + "]";
        final String libA = "com.acme.Util.a() [" + LIB + "]";
        assertEquals(List.of("com.acme.Other.c()", libA, appA, "com.acme.Util.b()"),
                List.of(methods.getMeasuredObjects()));
        assertEquals(1.0, methods.getValueForMetric(MethodMetrics.LINES_OF_CODE, appA));
        assertEquals(2.0, methods.getValueForMetric(MethodMetrics.LINES_OF_CODE, libA));
        assertSame(app.getMethods()[0], element(methods, appA));
        assertSame(lib.getMethods()[0], element(methods, libA));
    }

    public void testSameClassInTwoSourceRootsOfAModuleNamesTheRoots() throws IOException {
        appTests = myFixture.getTempDirFixture().findOrCreateDir("tests");
        PsiTestUtil.addSourceRoot(getModule(), appTests, true);
        addAppClass("package com.acme; public class Util { void a() { } }");
        addClass(appTests, "package com.acme; public class Util { void a() { } void b() { } }");
        addClass(libSrc, "package com.acme; public class Util { }");

        final MetricsResult classes = calculate().getResults(MetricLevel.CLASS);

        // the module is enough for the class of lib; the two of the test module also name their source root
        final String main = "com.acme.Util [" + APP + ", src]";
        final String tests = "com.acme.Util [" + APP + ", tests]";
        final String lib = "com.acme.Util [" + LIB + "]";
        assertEquals(List.of(lib, main, tests), List.of(classes.getMeasuredObjects()));
        assertEquals(1.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, main));
        assertEquals(2.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, tests));
        assertEquals(0.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, lib));
    }

    public void testSnapshotAndExportKeepBothClasses() throws IOException {
        addAppClass("package com.acme; public class Util { void a() { } }");
        addClass(libSrc, "package com.acme; public class Util { void a() { } void b() { } }");
        final MetricsRun run = calculate();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        final String appUtil = "com.acme.Util [" + APP + "]";
        final String libUtil = "com.acme.Util [" + LIB + "]";

        final File file = File.createTempFile("snapshot", ".xml");
        try {
            SnapshotFile.write(run, file.getPath());
            final MetricsRun read = SnapshotFile.read(file).run();
            assertNotNull(read);
            final MetricsResult classes = read.getResults(MetricLevel.CLASS);
            assertEquals(List.of(libUtil, appUtil), List.of(classes.getMeasuredObjects()));
            assertEquals(1.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, appUtil));
            assertEquals(2.0, classes.getValueForMetric(ClassMetrics.NUM_OPERATIONS_ADDED, libUtil));
        } finally {
            Files.deleteIfExists(file.toPath());
        }

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        Exporter.export(new CSVExporter(run), out);
        final String csv = out.toString(StandardCharsets.UTF_8);
        assertTrue(csv, csv.contains(appUtil + ",1"));
        assertTrue(csv, csv.contains(libUtil + ",2"));
    }

    // The values of a class metric whose end fails are dropped; the classes with the same name keep their qualified
    // keys for the metrics that end after it, even one that records only one of them
    public void testAMetricThatFailsInEndLeavesTheKeysQualified() {
        addAppClass("package com.acme; public class Util { }");
        final PsiClass lib = addClass(libSrc, "package com.acme; public class Util { void b() { } }");
        final TestMetric measured = new TestMetric("Measured", "Measured", "Measured", MetricLevel.CLASS);
        measured.computation(() -> (ClassMeasure) (aClass, context, out) -> out.value(1));
        final TestMetric failsInEnd = new TestMetric("FailsInEnd", "FailsInEnd", "FailsInEnd", MetricLevel.CLASS);
        failsInEnd.computation(() -> new ClassesInEnd(failsInEnd, aClass -> true, true));
        final TestMetric withMethods = new TestMetric("WithMethods", "WithMethods", "WithMethods", MetricLevel.CLASS);
        withMethods.computation(() -> new ClassesInEnd(withMethods, aClass -> aClass.getMethods().length > 0, false));
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(() -> run[0] = BackgroundRun.calculate(getProject(),
                new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("p", measured, failsInEnd, withMethods), 60_000));

        assertEquals(errors.toString(), 1, errors.size());
        final MetricsResult classes = run[0].getResults(MetricLevel.CLASS);
        final String appUtil = "com.acme.Util [" + APP + "]";
        final String libUtil = "com.acme.Util [" + LIB + "]";
        assertEquals(List.of(libUtil, appUtil), List.of(classes.getMeasuredObjects()));
        assertEquals(1.0, classes.getValueForMetric(withMethods, libUtil));
        assertNull(classes.getValueForMetric(withMethods, appUtil));
        assertNull(classes.getValueForMetric(failsInEnd, libUtil));
        assertSame(lib, element(classes, libUtil));
    }

    // A class accumulator that, in finish, posts 1 for each class it saw that passes the test, and then throws if
    // told to
    private static final class ClassesInEnd implements RunAccumulator {

        private final TestMetric metric;
        private final Predicate<PsiClass> test;
        private final boolean fails;
        private final List<PsiClass> classes = new ArrayList<>();

        ClassesInEnd(TestMetric metric, Predicate<PsiClass> test, boolean fails) {
            this.metric = metric;
            this.test = test;
            this.fails = fails;
        }

        @Override
        public void start(@NotNull RunContext context) {
        }

        @Override
        public void processFile(@NotNull PsiFile file) {
            if (file instanceof PsiJavaFile javaFile) {
                classes.addAll(List.of(javaFile.getClasses()));
            }
        }

        @Override
        public void finish(@NotNull ResultSink sink) {
            for (PsiClass aClass : classes) {
                if (test.test(aClass)) {
                    sink.record(metric, aClass, 1);
                }
            }
            if (fails) {
                throw new IllegalStateException("probe");
            }
        }
    }

    private static PsiElement element(MetricsResult results, String key) {
        return results.getElementForMeasuredObject(key);
    }
}
