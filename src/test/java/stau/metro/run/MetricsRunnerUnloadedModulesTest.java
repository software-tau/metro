package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import stau.metro.baseline.Acceptances;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.BackgroundRun;

import java.util.List;

/// MTR-185: a run records whether the project had unloaded modules when it ended, whose elements no run measures, so
/// that the acceptances of their elements are not taken as missing; what counts is the state at the end of the run,
/// not when the acceptances are pruned. A heavy project: a light one cannot load a module again.
public class MetricsRunnerUnloadedModulesTest extends HeavyPlatformTestCase {

    private MetricsRun wholeProject() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsRun run = new MetricsRun();
        PlatformTestUtil.waitForFuture(BackgroundRun.start(getProject(), scope,
                BackgroundRun.enabledProfile("probe", MethodMetrics.CYCLOMATIC_COMPLEXITY), run, indicator -> {
                }), 60_000);
        run.setScope(scope);
        return run;
    }

    @SuppressWarnings("deprecation")   // the blocking form, for a test in the EDT
    public void testUnloadedModulesAreRecordedAtTheEndOfTheRun() {
        final VirtualFile sources = getTempDir().createVirtualDir();
        VfsTestUtil.createFile(sources, "p/A.java", "package p; public class A { void m() {} }");
        PsiTestUtil.addSourceRoot(getModule(), sources);
        createModule("spare");
        final ModuleManager modules = ModuleManager.getInstance(getProject());
        final MetricsRun loaded = wholeProject();
        assertFalse(loaded.hasUnloadedModules());
        assertEquals(1, loaded.getSourceFiles());
        assertNull(Acceptances.undecidable(loaded));

        modules.setUnloadedModulesSync(List.of("spare"));
        final MetricsRun unloaded;
        try {
            assertFalse(modules.getUnloadedModuleDescriptions().isEmpty());
            unloaded = wholeProject();
        } finally {
            modules.setUnloadedModulesSync(List.of());
        }

        assertTrue(modules.getUnloadedModuleDescriptions().isEmpty());
        // recorded when the run ended, whatever the modules are now
        assertTrue(unloaded.hasUnloadedModules());
        assertEquals(Acceptances.Undecidable.UNLOADED_MODULES, Acceptances.undecidable(unloaded));
        assertFalse(loaded.hasUnloadedModules());
    }
}
