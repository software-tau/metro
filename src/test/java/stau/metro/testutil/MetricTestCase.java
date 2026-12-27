package stau.metro.testutil;

import com.intellij.analysis.AnalysisScope;
import com.intellij.codeInsight.daemon.ProblemHighlightFilter;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.jps.model.java.JavaResourceRootType;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runs a single metric over a few Java sources (or any project files), the same way {@code MetricsRunner} does,
 * through a {@link MetricPass}: prepare (with the declared inputs), begin, process every file, end; without isolating
 * failures, so that one fails the test.
 */
public abstract class MetricTestCase extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_21;
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            KotlinPlatforms.reset(getModule());
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    protected Map<String, Double> calculate(Metric metric, String... javaSources) {
        return calculate(metric, addClasses(javaSources));
    }

    /** Adds every source to the project and returns their files, in order. */
    protected List<PsiFile> addClasses(String... javaSources) {
        final List<PsiFile> files = new ArrayList<>();
        for (String source : javaSources) {
            files.add(myFixture.addClass(source).getContainingFile());
        }
        return files;
    }

    /** The scope of a run over just these files: the other files of the project stay outside it. */
    protected AnalysisScope scopeOf(List<PsiFile> files) {
        return new AnalysisScope(getProject(), files.stream().map(PsiFile::getVirtualFile).toList());
    }

    protected Map<String, Double> calculate(Metric metric, List<PsiFile> files) {
        return calculate(metric, new AnalysisScope(getProject()), files);
    }

    /** Like {@link #calculate(Metric, List)}, but the analysis scope is the given one (e.g. a subset of the files). */
    protected Map<String, Double> calculate(Metric metric, AnalysisScope scope, List<PsiFile> files) {
        final RecordingResultSink sink = new PartsCheckingResultSink();
        final MetricPass pass = MetricPass.of(metric);
        final RunContext context = new SimpleRunContext(getProject(), scope);
        pass.prepare(context);
        pass.begin(sink, context);
        for (PsiFile file : files) {
            pass.processFile(file, FileElements.of(file));
        }
        pass.end();
        return sink.getValues();
    }

    /**
     * Runs the test with a test source root, the directory {@code tests} of the temporary file system (add files
     * under it with {@code addFileToProject("tests/...")}), and removes the root afterwards. A test whose body is a
     * single expression passes a block, so that it is not ambiguous with the {@link Supplier} variant.
     */
    protected void underTestRoot(Runnable test) {
        underTestRoot(() -> {
            test.run();
            return null;
        });
    }

    /** Like {@link #underTestRoot(Runnable)}, and returns what the test returns. */
    protected <T> T underTestRoot(Supplier<T> test) {
        try {
            final VirtualFile testRoot = myFixture.getTempDirFixture().findOrCreateDir("tests");
            PsiTestUtil.addSourceRoot(getModule(), testRoot, true);
            try {
                return test.get();
            } finally {
                PsiTestUtil.removeSourceRoot(getModule(), testRoot);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Adds a file under a resource root next to the source root (not inside it, so that it is outside every Java source
     * root), runs the test with it and removes the root afterwards.
     */
    protected void underResourceRoot(String relativePath, String text, Consumer<PsiFile> test) {
        final VirtualFile srcRoot = ModuleRootManager.getInstance(getModule()).getSourceRoots()[0];
        try {
            final VirtualFile res = WriteAction.computeAndWait(() -> srcRoot.getParent().createChildDirectory(this, "res"));
            PsiTestUtil.addSourceRoot(getModule(), res, JavaResourceRootType.RESOURCE);
            try {
                final PsiFile file = WriteAction.computeAndWait(() -> {
                    VirtualFile dir = res;
                    final String[] parts = relativePath.split("/");
                    for (int i = 0; i < parts.length - 1; i++) {
                        dir = dir.createChildDirectory(this, parts[i]);
                    }
                    final VirtualFile created = dir.createChildData(this, parts[parts.length - 1]);
                    VfsUtil.saveText(created, text);
                    return PsiManager.getInstance(getProject()).findFile(created);
                });
                assertNotNull(file);
                assertFalse(ProblemHighlightFilter.shouldProcessFileInBatch(file));
                test.accept(file);
            } finally {
                PsiTestUtil.removeSourceRoot(getModule(), res);
                WriteAction.runAndWait(() -> res.delete(this));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
