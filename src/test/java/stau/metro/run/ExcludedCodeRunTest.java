package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiManager;
import com.intellij.psi.search.GlobalSearchScope;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.JavaMetricProvider;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.RunSettings;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.GoldenRun;
import stau.metro.testutil.SharedRunSettings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/// The code that the project excludes from the metrics is out of a run by every way in, and the rest of the code keeps
/// its values.
public class ExcludedCodeRunTest extends MetricsRunnerTestCase {

    private static final MetricDefinition LINES = ClassMetrics.LINES_OF_CODE;
    private static final MetricDefinition FILES = ProjectMetrics.NUM_FILES;

    private VirtualFile legacy;
    private VirtualFile old;
    private VirtualFile order;

    // The legacy code uses the rest and is used by it
    @Override
    protected void setUp() throws Exception {
        super.setUp();
        old = myFixture.addClass("""
                package shop.legacy;
                public class Old extends shop.Base {
                    shop.Order order;
                    public int price() { return order.total() + 1; }
                }
                """).getContainingFile().getVirtualFile();
        legacy = old.getParent();
        myFixture.addClass("package shop.legacy.deep; public class Deep { int one() { return 1; } }");
        myFixture.addClass("package shop; public class Base { protected int base() { return 0; } }");
        order = myFixture.addClass("""
                package shop;
                import shop.legacy.Old;
                public class Order extends Base {
                    private Old old;
                    /** The total. */
                    public int total() { return old == null ? base() : old.price(); }
                }
                """).getContainingFile().getVirtualFile();
        myFixture.addClass("package shop.legacies; public class Kept { shop.legacy.Old old; }");
    }

    private void exclude(VirtualFile... files) {
        ExcludedPaths.set(getProject(), getTestRootDisposable(), files);
    }

    private MetricsRun runOf(AnalysisScope scope) {
        final MetricsRun run = calculateInBackground(profile(LINES, FILES), scope);
        run.setOrigin("probe", scope);
        return run;
    }

    private static Double lines(MetricsRun run, String name) {
        return value(run, MetricLevel.CLASS, LINES, name);
    }

    public void testTheWholeProjectIsMeasuredWithoutTheExcludedCode() {
        exclude(legacy);

        final MetricsRun run = runOf(new AnalysisScope(getProject()));

        assertNull(lines(run, "shop.legacy.Old"));
        assertNull("what is below it too", lines(run, "shop.legacy.deep.Deep"));
        assertNotNull(lines(run, "shop.Order"));
        assertNotNull("a name that only begins the same", lines(run, "shop.legacies.Kept"));
        assertEquals(3.0, value(run, MetricLevel.PROJECT, FILES, "project"));
        assertEquals(3, run.getSourceFiles());
        assertEquals(2, run.getExcludedFiles());
        assertEquals(ExcludedCode.of(getProject()), run.getExcludedCode());
    }

    // Generated code is the model of what left out means. Every metric of every level, with the same classes left out by
    // each of the two ways: the rows, and the values of the classes that use them or that they use
    public void testEveryValueIsTheOneOfARunWhereThatCodeIsGenerated() {
        myFixture.addClass("package javax.annotation; public @interface Generated {}");
        final List<Metric> metrics = new JavaMetricProvider().getMetrics();
        final String whole = GoldenRun.lines(GoldenRun.calculateAll(getProject(), metrics));

        ExcludedPaths.set(getProject(), getTestRootDisposable(), legacy);
        final String excluded = GoldenRun.lines(GoldenRun.calculateAll(getProject(), metrics));

        ExcludedPaths.set(getProject(), getTestRootDisposable(), new String[0]);
        for (String name : List.of("shop.legacy.Old", "shop.legacy.deep.Deep")) {
            final PsiClass type = JavaPsiFacade.getInstance(getProject())
                    .findClass(name, GlobalSearchScope.projectScope(getProject()));
            assertNotNull(type);
            myFixture.saveText(type.getContainingFile().getVirtualFile(), type.getContainingFile().getText()
                    .replace("public class", "@javax.annotation.Generated public class"));
        }
        final String generated = GoldenRun.lines(GoldenRun.calculateAll(getProject(), metrics));

        assertTrue(whole, whole.contains("shop.legacy.Old"));
        assertFalse(excluded, excluded.contains("shop.legacy.Old"));
        assertEquals(withoutTheAnnotation(generated), withoutTheAnnotation(excluded));
    }

    // Only the generated classes have the annotation, which so is used in one of the two runs
    private static String withoutTheAnnotation(String lines) {
        return lines.lines().filter(line -> !line.contains("javax.annotation")).collect(Collectors.joining("\n"));
    }

    // The coupling of a class counts the excluded class it uses, as that of a class of a library
    public void testAClassStillDependsOnTheExcludedOneItUses() {
        final MetricsRun whole = calculateInBackground(profile(ClassMetrics.COUPLING_BETWEEN_OBJECTS),
                new AnalysisScope(getProject()));
        exclude(legacy);

        final MetricsRun run = calculateInBackground(profile(ClassMetrics.COUPLING_BETWEEN_OBJECTS),
                new AnalysisScope(getProject()));

        assertEquals(1.0, value(run, MetricLevel.CLASS, ClassMetrics.COUPLING_BETWEEN_OBJECTS, "shop.legacies.Kept"));
        assertEquals(1.0, value(whole, MetricLevel.CLASS, ClassMetrics.COUPLING_BETWEEN_OBJECTS,
                "shop.legacies.Kept"));
    }

    public void testAModuleADirectoryAndAFileFollowTheList() {
        exclude(legacy);

        final MetricsRun module = runOf(new AnalysisScope(getModule()));
        assertNull(lines(module, "shop.legacy.Old"));
        assertEquals(3, module.getSourceFiles());

        final AnalysisScope shop = new AnalysisScope(Objects.requireNonNull(
                PsiManager.getInstance(getProject()).findDirectory(order.getParent())));
        assertEquals(3, runOf(shop).getSourceFiles());
        assertEquals(2, runOf(shop).getExcludedFiles());

        final MetricsRun file = runOf(new AnalysisScope(getProject(), List.of(order)));
        assertEquals(1, file.getSourceFiles());
        assertEquals("only the files of the scope count", 0, file.getExcludedFiles());
    }

    public void testAScopeOfOnlyExcludedCodeHasNoSourceAndSaysHowMuchItIs() {
        exclude(legacy);
        final AnalysisScope scope = new AnalysisScope(Objects.requireNonNull(
                PsiManager.getInstance(getProject()).findDirectory(legacy)));

        assertFalse(TraversedFiles.hasSource(scope));
        assertEquals(2, TraversedFiles.countExcluded(scope));
        final MetricsRun run = runOf(scope);
        assertEquals(0, run.getSourceFiles());
        assertEquals(2, run.getExcludedFiles());
        assertFalse(run.hasResults());
    }

    public void testTheChangedFilesFollowTheList() {
        new FakeChangedFilesProvider(List.of(old, order)).install(getTestRootDisposable());
        exclude(legacy);

        final MetricsRun run = runOf(new ChangedFilesScope(getProject(), "main", null));

        assertNull(lines(run, "shop.legacy.Old"));
        assertNotNull(lines(run, "shop.Order"));
        assertEquals(1, run.getExcludedFiles());
    }

    // The same scope object is measured again, as Recalculate does
    public void testTheNextRunOfAScopeFollowsAChangeOfTheList() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        assertNotNull(lines(runOf(scope), "shop.legacy.Old"));
        exclude(old);
        final MetricsRun without = runOf(scope);
        assertNull(lines(without, "shop.legacy.Old"));
        assertNotNull(lines(without, "shop.legacy.deep.Deep"));
        ExcludedPaths.set(getProject(), getTestRootDisposable(), new String[0]);
        assertNotNull(lines(runOf(scope), "shop.legacy.Old"));
    }

    // What the run does not measure anyway is not counted as left out by the list
    public void testOnlyTheFilesThatTheListLeavesOutAreCounted() {
        myFixture.addFileToProject("shop/legacy/notes.md", "# Notes");
        myFixture.addClass("package javax.annotation; public @interface Generated { String[] value(); }");
        myFixture.addClass("package shop.legacy; @javax.annotation.Generated(\"x\") public class Made {}");
        assertEquals(0, TraversedFiles.countExcluded(new AnalysisScope(getProject())));
        exclude(legacy);

        assertEquals(2, TraversedFiles.countExcluded(new AnalysisScope(getProject())));
    }

    // Accepted before its code was excluded, a value is of an element that the run does not find: it says why
    public void testAnAcceptanceOfExcludedCodeIsMissingInARunThatSaysWhatItExcludes() {
        final Acceptances acceptances = Acceptances.of(List.of(
                new Acceptance(LINES, "shop.legacy.Old", 5.0, null),
                new Acceptance(LINES, "shop.Order", 5.0, null)));
        exclude(legacy);
        final MetricsRun run = runOf(new AnalysisScope(getProject()));
        run.setUnmeasuredLanguage(false);

        assertEquals(List.of("shop.legacy.Old"),
                acceptances.missingIn(run).stream().map(Acceptance::element).toList());
        assertEquals(2, run.getExcludedFiles());
    }

    public void testASnapshotKeepsWhatTheProjectExcluded() throws Exception {
        exclude(legacy);
        final MetricsRun run = runOf(new AnalysisScope(getProject()));
        final Path file = Files.createTempFile("excluded", ".met");
        try {
            SnapshotFile.write(run, file.toString());
            for (MetricsRun read : List.of(Objects.requireNonNull(SnapshotFile.read(file.toFile()).run()),
                    Objects.requireNonNull(SnapshotFile.readHeader(file)))) {
                assertEquals(run.getExcludedCode(), read.getExcludedCode());
                assertEquals(2, read.getExcludedFiles());
                assertFalse(run.hasOtherExcludedCodeThan(read));
            }

            ExcludedPaths.set(getProject(), getTestRootDisposable(), new String[0]);
            final MetricsRun whole = runOf(new AnalysisScope(getProject()));
            assertTrue(whole.hasOtherExcludedCodeThan(run));
            SnapshotFile.write(whole, file.toString());
            assertFalse("as those of the versions before the list", Files.readString(file).contains("excluded"));
            assertTrue(Objects.requireNonNull(SnapshotFile.readHeader(file)).getExcludedCode().isEmpty());
        } finally {
            Files.delete(file);
        }
    }

    // As the list of excluded code: the options decide which files are measured
    public void testARunAndItsSnapshotKeepTheMeasurementOptions() throws Exception {
        final Path file = Files.createTempFile("options", ".met");
        try {
            for (RunSettings settings : List.of(new RunSettings(true, true, false, false), RunSettings.DEFAULT)) {
                SharedRunSettings.share(getProject(), settings, getTestRootDisposable());
                final MetricsRun run = runOf(new AnalysisScope(getProject()));
                assertEquals(settings.measured(), run.getOptions());

                SnapshotFile.write(run, file.toString());
                for (MetricsRun read : List.of(Objects.requireNonNull(SnapshotFile.read(file.toFile()).run()),
                        Objects.requireNonNull(SnapshotFile.readHeader(file)))) {
                    assertEquals(settings.measured(), read.getOptions());
                    assertNull(LeftOut.between(run, read));
                }
            }
            // those of the versions before the options do not say them, which is not that all were off
            Files.writeString(file, Files.readString(file).replace(" options=\"\"", ""));
            final MetricsRun old = Objects.requireNonNull(SnapshotFile.readHeader(file));
            assertNull(old.getOptions());
            SharedRunSettings.share(getProject(), new RunSettings(true, false, false, false),
                    getTestRootDisposable());
            assertEquals(Set.of(), runOf(new AnalysisScope(getProject())).optionsOnlyInOneOf(old));
        } finally {
            Files.delete(file);
        }
    }
}
