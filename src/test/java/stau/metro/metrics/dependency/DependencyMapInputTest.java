package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.Processor;
import com.intellij.util.containers.ContainerUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// The pass that builds [DependencyMap#INPUT]: a file that fails is logged and skipped, and the map is kept.
public class DependencyMapInputTest extends MetricTestCase {

    /// A map that fails on the files whose name starts with `Bad`.
    private static final class FailingMap extends DependencyMap {
        @Override
        public void collect(PsiElement element) {
            if (((PsiFile) element).getName().startsWith("Bad")) {
                throw new IllegalStateException("probe");
            }
            super.collect(element);
        }
    }

    public void testAFileThatFailsDoesNotLoseTheMap() {
        addDependencyFixture();

        checkTheMapIsKept(new AnalysisScope(getProject()));
    }

    public void testWhichFileFailsFirstDoesNotMatter() {
        addDependencyFixture();

        checkTheMapIsKept(orderedScope(Comparator.comparing(VirtualFile::getPath)));
        checkTheMapIsKept(orderedScope(Comparator.comparing(VirtualFile::getPath).reversed()));
    }

    private void addDependencyFixture() {
        myFixture.addClass("package p; public class A {}");
        myFixture.addClass("package p; public class B { A a; }");
        myFixture.addClass("package p; public class Bad1 { A a; }");
        myFixture.addClass("package p; public class Bad2 { A a; }");
        myFixture.addClass("package p; public class Bad3 { A a; }");
    }

    private void checkTheMapIsKept(AnalysisScope scope) {
        final RunContext context = new SimpleRunContext(getProject(), scope);
        final DependencyMap[] map = new DependencyMap[1];
        final List<String> warnings = new ArrayList<>();
        final List<Throwable> causes = new ArrayList<>();

        final List<String> errors = loggedErrors(() -> map[0] = buildInBackground(context), warnings, causes);

        final PsiClass b = JavaPsiFacade.getInstance(getProject())
                .findClass("p.B", GlobalSearchScope.allScope(getProject()));
        assertEquals(Set.of("p.A"), map[0].calculateDependencies(b).stream()
                .map(PsiClass::getQualifiedName).collect(Collectors.toSet()));
        // one error with the trace, for whichever failing file the scope visits first: its file set is ordered by
        // file id, not name; the rest go to debug and are only counted in one warning without a trace
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.toString(), errors.getFirst().startsWith("Dependency map failed on ")
                && errors.getFirst().matches(".*/Bad[123]\\.java"));
        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.toString(), warnings.getFirst().contains("Dependency map failed on 3 files"));
        assertNull(causes.getFirst());
    }

    /// Builds in a pooled thread under a progress indicator, as the task of a run does: without read access.
    private DependencyMap buildInBackground(RunContext context) {
        final CompletableFuture<DependencyMap> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(
                        () -> DependencyMap.build(context, FailingMap::new), new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }

    /// The project scope, its files visited in the given order instead of the order of its file set.
    private AnalysisScope orderedScope(Comparator<VirtualFile> order) {
        return new AnalysisScope(getProject()) {
            @Override
            public boolean accept(@NotNull Processor<? super VirtualFile> processor) {
                final List<VirtualFile> files = new ArrayList<>();
                super.accept(files::add);
                files.sort(order);
                return ContainerUtil.process(files, processor);
            }
        };
    }
}
