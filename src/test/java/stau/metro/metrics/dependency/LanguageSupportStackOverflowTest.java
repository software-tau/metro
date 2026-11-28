package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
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
import java.util.stream.Collectors;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// A language support that overflows the stack on a file, as the Kotlin compiler can when it resolves a huge
/// expression, loses that file only: the map is built and the classes of the other files keep their dependencies.
public class LanguageSupportStackOverflowTest extends MetricTestCase {

    /// Handles `.txt` files and overflows the stack on each of them.
    private static final class OverflowingSupport implements LanguageSupport {
        @Override
        public boolean handles(@NotNull PsiFile file) {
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
            throw new StackOverflowError("probe");
        }
    }

    public void testAStackOverflowOfALanguageSupportLosesOnlyItsFile() {
        LanguageSupport.EXTENSION_POINT_NAME.getPoint()
                .registerExtension(new OverflowingSupport(), getTestRootDisposable());
        myFixture.addClass("package p; public class A {}");
        myFixture.addClass("package p; public class B { A a; }");
        myFixture.addFileToProject("p/Probe.txt", "probe");

        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final DependencyMap[] map = new DependencyMap[1];

        final List<String> errors = loggedErrors(() -> map[0] = buildInBackground(context));

        final PsiClass b = JavaPsiFacade.getInstance(getProject())
                .findClass("p.B", GlobalSearchScope.allScope(getProject()));
        assertEquals(1, errors.size());
        assertTrue(errors.toString(), errors.getFirst().matches("Dependency map failed on .*/Probe\\.txt"));
        assertEquals(Set.of("p.A"), map[0].calculateDependencies(b).stream()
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
