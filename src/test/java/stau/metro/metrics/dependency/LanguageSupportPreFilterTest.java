package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.DependencySink;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.RowContribution;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/// The map only reads a file that is not Java when a support [may handle][LanguageSupport#mayHandle] its type, so a
/// project without the files of a language pays nothing for its support; a Kotlin file is still read.
public class LanguageSupportPreFilterTest extends MetricTestCase {

    /// Would handle `.txt` files, but rules them out by their type: whatever it is asked of a file is recorded.
    private static final class RuledOutSupport implements LanguageSupport {
        private final List<String> asked = new CopyOnWriteArrayList<>();

        @Override
        public boolean mayHandle(@NotNull VirtualFile file) {
            return false;
        }

        @Override
        public boolean handles(@NotNull PsiFile file) {
            asked.add("handles " + file.getName());
            return file.getName().endsWith(".txt");
        }

        @Override
        public @Nullable LanguageMeasure measure(@NotNull Metric metric) {
            return null;
        }

        @Override
        public @Nullable RowContribution rowContribution(@NotNull Metric metric) {
            return null;
        }

        @Override
        public void collectDependencies(@NotNull PsiFile file, @NotNull DependencySink sink) {
            asked.add("collectDependencies " + file.getName());
        }
    }

    public void testAFileThatNoSupportMayHandleIsNotRead() {
        final RuledOutSupport support = new RuledOutSupport();
        LanguageSupport.EXTENSION_POINT_NAME.getPoint().registerExtension(support, getTestRootDisposable());
        myFixture.addClass("package p; public class A {}");
        myFixture.addFileToProject("p/Probe.txt", "probe");
        myFixture.addFileToProject("p/K.kt", "package p\nclass K { val a: A? = null }\n");

        final DependencyMap map = buildInBackground(new SimpleRunContext(getProject(), new AnalysisScope(getProject())));

        assertEquals(List.of(), support.asked.stream().filter(asked -> asked.endsWith(".txt")).toList());
        final PsiClass a = JavaPsiFacade.getInstance(getProject())
                .findClass("p.A", GlobalSearchScope.allScope(getProject()));
        assertEquals(Set.of("p.K"), map.calculateDependents(a).stream()
                .map(PsiClass::getQualifiedName).collect(Collectors.toSet()));
    }

    /// Builds in a pooled thread under a progress indicator, as the task of a run does.
    private DependencyMap buildInBackground(RunContext context) {
        final CompletableFuture<DependencyMap> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(
                        () -> DependencyMap.build(context, DependencyMap::new), new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }
}
