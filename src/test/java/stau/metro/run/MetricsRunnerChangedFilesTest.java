package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.util.ExceptionUtil;
import org.jetbrains.jps.model.java.JavaSourceRootType;
import org.jetbrains.jps.model.java.JpsJavaExtensionService;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.RunSettings;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.SharedRunSettings;

import java.util.List;
import java.util.Locale;
import java.util.Set;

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
        assertEquals("The changed files cannot be listed, because the project is not in a Git repository or the Git plugin "
                + "of the IDE is disabled. Enable the plugin, or measure another scope.", cause.getMessage());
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

    // A module keeps the files it found the first time it was asked: a recalculation or a repeat of the same scope
    // must still see the files created in it since then
    public void testAFileCreatedInTheModuleBetweenTwoRunsIsMeasured() {
        installProvider();
        final MetricDefinition files = ProjectMetrics.NUM_FILES;
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", new AnalysisScope(getModule()));
        assertEquals(2.0, value(calculateInBackground(profile(files), scope), MetricLevel.PROJECT, files, "project"));

        final PsiFile created = myFixture.addClass("package p; public class NewService {}").getContainingFile();
        provider.files = List.of(a.getVirtualFile(), b.getVirtualFile(), created.getVirtualFile());

        final MetricsRun again = calculateInBackground(profile(files, ClassMetrics.LINES_OF_CODE), scope);
        assertEquals(3.0, value(again, MetricLevel.PROJECT, files, "project"));
        assertNotNull(value(again, MetricLevel.CLASS, ClassMetrics.LINES_OF_CODE, "p.NewService"));
    }

    public void testAFileCreatedInTheDirectoryBetweenTwoListingsIsListed() {
        installProvider();
        final PsiDirectory directory = a.getContainingDirectory();
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", new AnalysisScope(directory));
        assertEquals(Set.of(a.getVirtualFile(), b.getVirtualFile()), scope.resolve().getFiles());

        final PsiFile created = myFixture.addClass("package p; public class NewService {}").getContainingFile();
        provider.files = List.of(a.getVirtualFile(), created.getVirtualFile());

        assertEquals(Set.of(a.getVirtualFile(), created.getVirtualFile()), scope.resolve().getFiles());
    }

    // The scope of a module or a directory does not have the generated sources once it has listed its files, but a run
    // over it measures them with that option, and so does one of what changed in it
    public void testAChangedGeneratedFileIsMeasuredWithinAModuleAndADirectory() throws Exception {
        installProvider();
        final VirtualFile src = ModuleRootManager.getInstance(getModule()).getSourceRoots()[0];
        final VirtualFile generated = WriteAction.computeAndWait(() -> src.createChildDirectory(this, "generated"));
        PsiTestUtil.addSourceRoot(getModule(), generated, JavaSourceRootType.SOURCE,
                JpsJavaExtensionService.getInstance().createSourceRootProperties("", true));
        try {
            final VirtualFile file = WriteAction.computeAndWait(() -> {
                final VirtualFile created = generated.createChildData(this, "G.java");
                VfsUtil.saveText(created, "public class G {}");
                return created;
            });
            provider.files = List.of(a.getVirtualFile(), file);
            final PsiDirectory directory = PsiManager.getInstance(getProject()).findDirectory(src);
            assertNotNull(directory);

            for (AnalysisScope within : List.of(new AnalysisScope(getProject()), new AnalysisScope(getModule()),
                    new AnalysisScope(directory))) {
                final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", within);
                SharedRunSettings.share(getProject(), new RunSettings(true, false, false, false),
                        getTestRootDisposable());
                assertNotNull(scope.getDisplayName(), linesOfG(scope));
                SharedRunSettings.share(getProject(), RunSettings.DEFAULT, getTestRootDisposable());
                assertNull(scope.getDisplayName(), linesOfG(scope));
            }
            // what changed out of the directory is still left out
            SharedRunSettings.share(getProject(), new RunSettings(true, false, false, false),
                    getTestRootDisposable());
            final ChangedFilesScope other = new ChangedFilesScope(getProject(), "main",
                    new AnalysisScope(a.getContainingDirectory()));
            assertEquals(Set.of(a.getVirtualFile()), other.resolve().getFiles());
        } finally {
            PsiTestUtil.removeSourceRoot(getModule(), generated);
            WriteAction.runAndWait(() -> generated.delete(this));
        }
    }

    private Double linesOfG(AnalysisScope scope) {
        return value(calculateInBackground(profile(ClassMetrics.LINES_OF_CODE), scope), MetricLevel.CLASS,
                ClassMetrics.LINES_OF_CODE, "G");
    }

    // The scope is gone with the directory it is within, as that directory's own scope is
    public void testTheScopeIsInvalidOnceTheDirectoryItIsWithinIsDeleted() throws Exception {
        installProvider();
        final PsiDirectory directory = a.getContainingDirectory();
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", new AnalysisScope(directory));
        final ChangedFilesScope resolved = scope.resolve();
        assertTrue(ReadAction.computeBlocking(scope::isValid));
        assertTrue(ReadAction.computeBlocking(resolved::isValid));

        WriteAction.runAndWait(() -> directory.getVirtualFile().delete(this));

        assertFalse(ReadAction.computeBlocking(scope::isValid));
        assertFalse(ReadAction.computeBlocking(resolved::isValid));
        assertTrue(scope.resolve().getFiles().isEmpty());
        assertTrue(new ChangedFilesScope(getProject(), "main", null).isValid());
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
            assertTrue(scope.getCoverageNotice(), scope.getCoverageNotice().startsWith(
                    "Package, module, file type and project metrics of this run cover only"));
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
