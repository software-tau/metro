package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.util.ExceptionUtil;
import com.intellij.util.TimeoutUtil;
import org.jetbrains.jps.model.java.JavaResourceRootType;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.profile.MetricsProfile;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;

public class MetricsRunnerScopeTest extends MetricsRunnerTestCase {

    public void testDependencyMapInputWaitsForIndexing() {
        myFixture.addClass("package p; public class A {}");
        myFixture.addClass("package p; public class B { A a; }");
        final MetricDefinition metric = ClassMetrics.NUM_DEPENDENTS;
        final MetricsRun run = new MetricsRun();
        Future<?> future = null;
        final DumbModeTestUtils.EternalTaskShutdownToken token =
                DumbModeTestUtils.startEternalDumbModeTask(getProject());
        try {
            future = startInBackground(profile(metric), new AnalysisScope(getProject()), run);
            TimeoutUtil.sleep(500);
            assertFalse(future.isDone());
        } finally {
            try {
                DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
            } finally {
                if (future != null) {
                    try {
                        PlatformTestUtil.waitForFuture(future, 60_000);
                    } catch (Throwable ignored) {
                        // best effort, so that the run never outlives the test; a failure is reported below
                    }
                }
            }
        }

        PlatformTestUtil.waitForFuture(future, 60_000);

        assertEquals(1.0, value(run, MetricLevel.CLASS, metric, "p.A"));
    }

    public void testRealRunSkipsBinaryExcludedAndOutsideFiles() throws IOException {
        final PsiFile a = myFixture.addClass("package p; public class A {}").getContainingFile();
        final PsiFile b = myFixture.addClass("package p; public class B { A a; }").getContainingFile();
        final PsiFile c = myFixture.addFileToProject("ex/C.java", "package ex; public class C { p.A a; }");
        final VirtualFile exDir = c.getVirtualFile().getParent();
        final VirtualFile bin = WriteAction.computeAndWait(() -> {
            final VirtualFile file = a.getVirtualFile().getParent().createChildData(this, "data.bin");
            file.setBinaryContent(new byte[]{0, 1, 2, 3, (byte) 0xFF});
            return file;
        });
        VirtualFile outside = null;
        boolean excluded = false;
        try {
            outside = WriteAction.computeAndWait(() -> {
                // the root of the temporary file system, above the /src content root
                final VirtualFile root = a.getVirtualFile().getParent().getParent().getParent();
                final VirtualFile file = root.createChildDirectory(this, "outside").createChildData(this, "D.java");
                VfsUtil.saveText(file, "package q; public class D { p.A a; }");
                return file;
            });
            PsiTestUtil.addExcludedRoot(getModule(), exDir);
            excluded = true;
            final VirtualFile outsideFile = outside;
            assertTrue(bin.getFileType().isBinary());
            assertFalse(ProjectFileIndex.getInstance(getProject()).isInContent(outsideFile));
            final MetricDefinition project = ProjectMetrics.NUM_FILES;
            final MetricDefinition fileType = FileTypeMetrics.NUM_FILES;
            final MetricDefinition dependents = ClassMetrics.NUM_DEPENDENTS;
            final AnalysisScope scope = new AnalysisScope(getProject(),
                    List.of(a.getVirtualFile(), b.getVirtualFile(), c.getVirtualFile(), bin, outsideFile));

            final MetricsRun run = calculateInBackground(profile(project, fileType, dependents), scope);

            assertEquals(2.0, value(run, MetricLevel.PROJECT, project, "project"));
            assertEquals(List.of("JAVA"),
                    List.of(run.getResults(MetricLevel.FILE_TYPE).getMeasuredObjects()));
            assertEquals(2.0, value(run, MetricLevel.FILE_TYPE, fileType, "JAVA"));
            assertEquals(1.0, value(run, MetricLevel.CLASS, dependents, "p.A"));
            assertNull(value(run, MetricLevel.CLASS, dependents, "ex.C"));
            assertNull(value(run, MetricLevel.CLASS, dependents, "q.D"));
        } finally {
            try {
                if (excluded) {
                    PsiTestUtil.removeExcludedRoot(getModule(), exDir);
                }
            } finally {
                if (outside != null) {
                    final VirtualFile dir = outside.getParent();
                    WriteAction.runAndWait(() -> dir.delete(this));
                }
            }
        }
    }

    public void testRealRunAndDependencyMapInputSkipJavaFilesUnderResourceRoots() throws IOException {
        final PsiFile a = myFixture.addClass("package p; public class A {}").getContainingFile();
        final PsiFile b = myFixture.addClass("package p; public class B { A a; }").getContainingFile();
        final VirtualFile srcRoot = a.getVirtualFile().getParent().getParent();
        final VirtualFile res = WriteAction.computeAndWait(() -> srcRoot.getParent().createChildDirectory(this, "res"));
        PsiTestUtil.addSourceRoot(getModule(), res, JavaResourceRootType.RESOURCE);
        try {
            final PsiFile t = WriteAction.computeAndWait(() -> {
                final VirtualFile dir = res.createChildDirectory(this, "tpl");
                final VirtualFile java = dir.createChildData(this, "T.java");
                VfsUtil.saveText(java, "package tpl; public class T { p.A a; }");
                final VirtualFile yml = res.createChildData(this, "app.yml");
                VfsUtil.saveText(yml, "a: 1");
                return PsiManager.getInstance(getProject()).findFile(java);
            });
            assertNotNull(t);
            final MetricDefinition files = ProjectMetrics.NUM_FILES;
            final MetricDefinition classes = ProjectMetrics.NUM_CLASSES;
            final MetricDefinition dependents = ClassMetrics.NUM_DEPENDENTS;
            final AnalysisScope scope = new AnalysisScope(getProject());

            final MetricsRun run = calculateInBackground(profile(files, classes, dependents), scope);

            assertEquals(3.0, value(run, MetricLevel.PROJECT, files, "project"));
            assertEquals(2.0, value(run, MetricLevel.PROJECT, classes, "project"));
            assertEquals(1.0, value(run, MetricLevel.CLASS, dependents, "p.A"));
            assertNull(value(run, MetricLevel.CLASS, dependents, "tpl.T"));
        } finally {
            PsiTestUtil.removeSourceRoot(getModule(), res);
            WriteAction.runAndWait(() -> res.delete(this));
        }
    }

    public void testARunWithTheSameScopeMeasuresTheFilesCreatedSinceTheLastRun() {
        myFixture.addClass("class First {}");
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsProfile profile = profile(ClassMetrics.LINES_OF_CODE);
        final MetricsRun first = calculateInBackground(profile, scope);
        assertEquals(List.of("First"),
                List.of(first.getResults(MetricLevel.CLASS).getMeasuredObjects()));
        myFixture.addClass("class CreatedLater {}");

        final MetricsRun second = calculateInBackground(profile, scope);

        assertEquals(List.of("CreatedLater", "First"),
                List.of(second.getResults(MetricLevel.CLASS).getMeasuredObjects()));
    }

    public void testARunOverAScopeThatIsNoLongerValidCalculatesNothing() throws IOException {
        final PsiFile file = myFixture.addClass("class Gone {}").getContainingFile();
        final AnalysisScope scope = new AnalysisScope(file);
        WriteAction.runAndWait(() -> file.getVirtualFile().delete(this));
        final ProbeMetric probe = new ProbeMetric("Probe", Step.NONE);
        final MetricsRun run = new MetricsRun();

        // R2-4: the run is cancelled, so that its caller does not take it for a run with no values
        try {
            PlatformTestUtil.waitForFuture(startInBackground(profile(probe), scope, run), 60_000);
            fail("The run must end cancelled");
        } catch (AssertionError error) {
            assertNotNull(error.toString(), ExceptionUtil.findCause(error, CancellationException.class));
        }
        assertTrue(runIndicator.isCanceled());
        assertNull(probe.last);
        assertFalse(run.hasResults());
    }
}
