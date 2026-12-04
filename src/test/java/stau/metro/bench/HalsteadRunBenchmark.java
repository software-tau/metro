package stau.metro.bench;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.metrics.complexity.HalsteadVisitor;
import stau.metro.run.FileElements;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.testutil.BackgroundRun;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/// Times a metrics run of a profile with only the twelve Halstead metrics (six per method, six per class) over the
/// same corpus as [MetricsRunBenchmark]: one warm-up run and then five timed ones, with the PSI caches dropped before
/// each. It reports the wall time and the CPU time of the thread that runs the metrics; compare the CPU time when the
/// machine is busy. Run with `./gradlew test -Pbenchmark=true --tests stau.metro.bench.HalsteadRunBenchmark`; the
/// report goes to build/benchmark/halstead-run.txt.
public class HalsteadRunBenchmark extends LightJavaCodeInsightFixtureTestCase {

    private static final List<String> LIBRARIES = List.of("guava", "commons-math3", "commons-collections4");
    private static final Path OUT = Path.of("build", "benchmark");

    private static final LightProjectDescriptor LIBRARY_MODULES = new ProjectDescriptor(LanguageLevel.JDK_21) {
        @Override
        public void setUpProject(@NotNull Project project, @NotNull SetupHandler handler) throws Exception {
            super.setUpProject(project, handler);
            WriteAction.run(() -> {
                for (String library : LIBRARIES) {
                    final Module module = createModule(project, FileUtil.getTempDirectory() + "/" + library + ".iml");
                    createContentEntry(module, createSourceRoot(module, library + "_src"));
                }
            });
        }
    };

    private final StringBuilder report = new StringBuilder();
    private final List<VirtualFile> corpusFiles = new ArrayList<>();

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return LIBRARY_MODULES;
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            WriteAction.runAndWait(() -> {
                for (String library : LIBRARIES) {
                    final VirtualFile root = VirtualFileManager.getInstance().findFileByUrl("temp:///" + library + "_src");
                    for (VirtualFile child : root.getChildren()) {
                        child.delete(this);
                    }
                }
            });
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    public void testHalsteadOnlyProfile() throws IOException {
        final String corpus = System.getProperty("stau.benchmark.corpus");
        assertNotNull("Run with ./gradlew test -Pbenchmark=true", corpus);
        copyCorpus(Path.of(corpus));
        final List<Metric> halstead = CatalogTestSupport.builtInMetrics().stream()
                .filter(metric -> metric.getId().matches("(method|class)\\.halstead-.*"))
                .sorted(Comparator.comparing(Metric::getId))
                .toList();
        assertEquals(12, halstead.size());
        line("Corpus: %d files; %d Halstead metrics", corpusFiles.size(), halstead.size());

        run("warm-up", halstead);
        final List<long[]> times = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            times.add(run("run " + i, halstead));
        }
        // the machine may be busy with other work, so the CPU time of the thread that runs the metrics is the figure
        // to compare; the wall time is for reference
        line("Median CPU %d ms (fastest %d, slowest %d); median wall %d ms", median(times, 1), min(times, 1),
                max(times, 1), median(times, 0));
        traversals();
        System.out.println(report);
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve("halstead-run.txt"), report, StandardCharsets.UTF_8);
    }

    // the cost of the traversals alone, with the references already resolved: every method visited six times, as the
    // six method measures did, and once, as they do now
    private void traversals() {
        final PsiManager psiManager = PsiManager.getInstance(getProject());
        final Runnable once = () -> forEachMethod(psiManager, 1);
        final Runnable sixTimes = () -> forEachMethod(psiManager, 6);
        onPooledThread(once);
        for (int i = 1; i <= 3; i++) {
            final long[] six = onPooledThread(sixTimes);
            final long[] one = onPooledThread(once);
            line("Traversals of every method, references resolved (round %d): six per method %d ms CPU, one per "
                    + "method %d ms CPU", i, six[1], one[1]);
        }
    }

    private void forEachMethod(PsiManager psiManager, int times) {
        for (VirtualFile file : corpusFiles) {
            ReadAction.runBlocking(() -> {
                for (PsiMethod method : FileElements.of(psiManager.findFile(file)).methods()) {
                    for (int i = 0; i < times; i++) {
                        method.accept(new HalsteadVisitor());
                    }
                }
            });
        }
    }

    private long[] run(String name, List<Metric> metrics) {
        WriteAction.run(() -> PsiManager.getInstance(getProject()).dropPsiCaches());
        System.gc();
        final long[] millis = onPooledThread(() -> new MetricsRunner(getProject(), new AnalysisScope(getProject()))
                .calculateMetrics(MetricsRunner.enabledMetrics(BackgroundRun.enabledProfile("halstead", metrics)), new MetricsRun()));
        line("Halstead-only run (%s): wall %d ms, CPU %d ms", name, millis[0], millis[1]);
        return millis;
    }

    private static long median(List<long[]> times, int index) {
        return times.stream().mapToLong(t -> t[index]).sorted().skip(times.size() / 2).findFirst().orElseThrow();
    }

    private static long min(List<long[]> times, int index) {
        return times.stream().mapToLong(t -> t[index]).min().orElseThrow();
    }

    private static long max(List<long[]> times, int index) {
        return times.stream().mapToLong(t -> t[index]).max().orElseThrow();
    }

    private void copyCorpus(Path corpus) throws IOException {
        for (String library : LIBRARIES) {
            final Path dir = corpus.resolve(library);
            final VirtualFile root = VirtualFileManager.getInstance().findFileByUrl("temp:///" + library + "_src");
            final List<Path> sources;
            try (Stream<Path> walk = Files.walk(dir)) {
                sources = walk.filter(path -> path.toString().endsWith(".java")).sorted().toList();
            }
            WriteAction.runAndWait(() -> {
                for (Path source : sources) {
                    final String relative = FileUtil.toSystemIndependentName(dir.relativize(source).toString());
                    corpusFiles.add(VfsTestUtil.createFile(root, relative,
                            Files.readString(source, StandardCharsets.UTF_8)));
                }
            });
        }
    }

    // wall and CPU milliseconds of the work, run on a pooled thread
    private static long[] onPooledThread(Runnable work) {
        final CompletableFuture<long[]> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
                final long start = System.nanoTime();
                final long cpuStart = threads.getCurrentThreadCpuTime();
                ProgressManager.getInstance().runProcess(work, new EmptyProgressIndicator());
                future.complete(new long[]{(System.nanoTime() - start) / 1_000_000,
                        (threads.getCurrentThreadCpuTime() - cpuStart) / 1_000_000});
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 3_600_000);
    }

    private void line(String format, Object... args) {
        report.append(String.format(Locale.ROOT, format, args)).append('\n');
    }
}
