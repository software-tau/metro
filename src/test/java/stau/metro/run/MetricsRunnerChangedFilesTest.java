package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.util.ExceptionUtil;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.testutil.FakeChangedFilesProvider;

import java.util.List;
import java.util.Locale;

/// A run over the scope of the files changed since a reference: the files are listed when the run starts.
public class MetricsRunnerChangedFilesTest extends MetricsRunnerTestCase {

    private PsiFile a;
    private PsiFile b;
    private PsiFile c;
    private FakeChangedFilesProvider provider;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        a = myFixture.addClass("package p; public class A {}").getContainingFile();
        b = myFixture.addClass("package p; public class B { A a; }").getContainingFile();
        c = myFixture.addClass("package p; public class C { A a; }").getContainingFile();
    }

    // The extension point can be masked once per test: a test that needs no provider does not call this
    private void installProvider() {
        provider = new FakeChangedFilesProvider(List.of(a.getVirtualFile(), b.getVirtualFile()))
                .install(getTestRootDisposable());
    }

    public void testOnlyTheChangedFilesAreMeasured() {
        installProvider();
        final MetricDefinition files = ProjectMetrics.NUM_FILES;
        final MetricDefinition classes = ClassMetrics.LINES_OF_CODE;

        final MetricsRun run = calculateInBackground(profile(files, classes),
                new ChangedFilesScope(getProject(), "main", null));

        assertEquals(List.of("main"), provider.asked);
        assertEquals(2.0, value(run, MetricLevel.PROJECT, files, "project"));
        assertNotNull(value(run, MetricLevel.CLASS, classes, "p.A"));
        assertNotNull(value(run, MetricLevel.CLASS, classes, "p.B"));
        assertNull(value(run, MetricLevel.CLASS, classes, "p.C"));
    }

    // A recalculation of the same scope sees the files changed since the previous run
    public void testEachRunListsTheFilesAgain() {
        installProvider();
        final MetricDefinition files = ProjectMetrics.NUM_FILES;
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", null);
        assertEquals(2.0, value(calculateInBackground(profile(files), scope), MetricLevel.PROJECT, files, "project"));

        provider.files = List.of(a.getVirtualFile(), b.getVirtualFile(), c.getVirtualFile());
        assertEquals(3.0, value(calculateInBackground(profile(files), scope), MetricLevel.PROJECT, files, "project"));

        provider.files = List.of(c.getVirtualFile());
        assertEquals(1.0, value(calculateInBackground(profile(files), scope), MetricLevel.PROJECT, files, "project"));
        assertEquals(List.of("main", "main", "main"), provider.asked);
    }

    public void testNoChangedFilesMeasureNothing() {
        installProvider();
        provider.files = List.of();
        final MetricDefinition files = ProjectMetrics.NUM_FILES;

        final MetricsRun run = calculateInBackground(profile(files), new ChangedFilesScope(getProject(), "main", null));

        assertEquals(0.0, value(run, MetricLevel.PROJECT, files, "project"));
        assertTrue(new ChangedFilesScope(getProject(), "main", null).resolve().getFiles().isEmpty());
    }

    // MTR-119: only a README changed, which no metric of methods or classes measures: the project row is 0 and the
    // run has no results, unless a file type metric counts the README
    public void testChangedFilesWithNoSourceFileHaveNoResults() {
        installProvider();
        final PsiFile readme = myFixture.addFileToProject("README.md", "# Notes");
        provider.files = List.of(readme.getVirtualFile());
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", null);

        final MetricsRun run = calculateInBackground(profile(ProjectMetrics.NUM_FILES, ClassMetrics.LINES_OF_CODE),
                scope);
        assertEquals(0, run.getSourceFiles());
        assertFalse(run.hasResults());

        final MetricsRun fileTypes = calculateInBackground(profile(FileTypeMetrics.NUM_FILES), scope);
        assertEquals(0, fileTypes.getSourceFiles());
        assertTrue(fileTypes.hasResults());

        provider.files = List.of(readme.getVirtualFile(), a.getVirtualFile());
        final MetricsRun withSource = calculateInBackground(profile(ProjectMetrics.NUM_FILES), scope);
        assertEquals(1, withSource.getSourceFiles());
        assertTrue(withSource.hasResults());
    }

    public void testAReferenceThatCannotBeListedFailsTheRunWithItsMessage() {
        installProvider();
        provider.failure = () -> new ChangedFilesException("no such reference");

        final Throwable failure = failureOf(new ChangedFilesScope(getProject(), "nope", null));

        final ChangedFilesException cause = ExceptionUtil.findCause(failure, ChangedFilesException.class);
        assertNotNull(failure.toString(), cause);
        assertEquals("no such reference", cause.getMessage());
    }

    public void testWithoutAProviderTheRunFailsInsteadOfMeasuringTheWholeProject() {
        FakeChangedFilesProvider.installNone(getTestRootDisposable());

        final Throwable failure = StauLocale.withOverride(Locale.ENGLISH,
                () -> failureOf(new ChangedFilesScope(getProject(), "main", null)));

        final ChangedFilesException cause = ExceptionUtil.findCause(failure, ChangedFilesException.class);
        assertNotNull(failure.toString(), cause);
        assertEquals("The files changed cannot be listed: the project does not use Git", cause.getMessage());
    }

    // The scope chosen in the dialog limits the files: the ones changed that do not belong to it are left out
    public void testOnlyTheChangedFilesWithinTheChosenScopeAreMeasured() {
        installProvider();
        final AnalysisScope within = new AnalysisScope(getProject(), List.of(a.getVirtualFile(), c.getVirtualFile()));

        final ChangedFilesScope resolved = new ChangedFilesScope(getProject(), "main", within).resolve();

        // changed: a and b; within: a and c
        assertEquals(List.of(a.getVirtualFile()), List.copyOf(resolved.getFiles()));
        assertEquals("main", resolved.getReference());
    }

    public void testTestSourcesLeftOutOfTheChosenScopeAreNotMeasured() {
        installProvider();
        final AnalysisScope within = new AnalysisScope(getProject());
        within.setIncludeTestSource(false);
        final PsiFile test = myFixture.addFileToProject("test/TTest.java", "public class TTest {}");
        PsiTestUtil.addSourceRoot(getModule(), test.getVirtualFile().getParent(), true);
        provider.files = List.of(a.getVirtualFile(), test.getVirtualFile());

        final ChangedFilesScope resolved = new ChangedFilesScope(getProject(), "main", within).resolve();

        assertEquals(List.of(a.getVirtualFile()), List.copyOf(resolved.getFiles()));
    }

    public void testTheNameOfTheScopeSaysWhatItCovers() {
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", null);

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Only files changed since main", scope.getDisplayName());
            assertTrue(scope.getCoverageNotice(),
                    scope.getCoverageNotice().startsWith("Package, module and project metrics of this run cover only"));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("Solo ficheros cambiados desde main", scope.getDisplayName());
            return null;
        });
    }

    public void testTheNameOfAScopeWithinAnotherSaysWhichOne() {
        final AnalysisScope within = new AnalysisScope(getProject(), List.of(a.getVirtualFile()));
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", within);

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertTrue(scope.getDisplayName(), scope.getDisplayName().startsWith("Only files changed since main, within "));
            return null;
        });
        // the whole project is the usual scope and needs no mention
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Only files changed since main",
                    new ChangedFilesScope(getProject(), "main", new AnalysisScope(getProject())).getDisplayName());
            return null;
        });
    }

    private Throwable failureOf(ChangedFilesScope scope) {
        try {
            calculateInBackground(profile(ProjectMetrics.NUM_FILES), scope);
        } catch (Throwable failure) {
            return failure;
        }
        throw new AssertionError("The run should have failed");
    }
}
