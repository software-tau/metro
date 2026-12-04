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
import com.intellij.psi.JavaElementVisitor;
import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.run.FileElements;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.testutil.BackgroundRun;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/// Measurement for docs/plans/2026-11-23-objetivo-80s.md: one warm-up run of the full profile, then one run recorded
/// with JFR (profile settings) into build/benchmark/profile-run.jfr, with the GC time of each run; then the cost of the
/// walks every metric repeats (an empty walking visitor over every file, over every method body, and one walk that
/// hands every element to as many empty visitors as the profile has metrics). Run with
/// `./gradlew test -Pbenchmark=true --tests stau.metro.bench.ProfileRunBenchmark`; the report goes to
/// build/benchmark/profile-run.txt.
public class ProfileRunBenchmark extends LightJavaCodeInsightFixtureTestCase {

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

    public void testRecordedFullRun() throws IOException, ParseException {
        final String corpus = System.getProperty("stau.benchmark.corpus");
        assertNotNull("Run with ./gradlew test -Pbenchmark=true", corpus);
        copyCorpus(Path.of(corpus));
        final List<Metric> all = CatalogTestSupport.builtInMetrics().stream()
                .sorted(Comparator.comparing(Metric::getId))
                .toList();
        line("Corpus: %d files; %d metrics; max heap %d MB", corpusFiles.size(), all.size(),
                Runtime.getRuntime().maxMemory() / (1024 * 1024));

        run("warm-up", all);
        Files.createDirectories(OUT);
        try (Recording recording = new Recording(Configuration.getConfiguration("profile"))) {
            recording.start();
            run("recorded", all);
            recording.stop();
            recording.dump(OUT.resolve("profile-run.jfr"));
        }
        run("again, not recorded", all);

        walks(all.size());
        System.out.println(report);
        Files.writeString(OUT.resolve("profile-run.txt"), report, StandardCharsets.UTF_8);
    }

    private void run(String name, List<Metric> metrics) {
        WriteAction.run(() -> PsiManager.getInstance(getProject()).dropPsiCaches());
        System.gc();
        final long gcBefore = gcMillis();
        final long countBefore = gcCount();
        final List<Metric> enabled = MetricsRunner.enabledMetrics(BackgroundRun.enabledProfile("profile", metrics));
        final long millis = onPooledThread(() -> new MetricsRunner(getProject(), new AnalysisScope(getProject()))
                .calculateMetrics(enabled, new MetricsRun()));
        line("Full run (%s): %d ms; GC %d ms in %d collections", name, millis, gcMillis() - gcBefore,
                gcCount() - countBefore);
    }

    // the walk every metric repeats on its own, and the cost of one walk shared by as many visitors as metrics
    private void walks(int metrics) {
        final PsiManager psiManager = PsiManager.getInstance(getProject());
        final long fileWalk = onPooledThread(() -> forEachFile(psiManager,
                file -> file.accept(new JavaRecursiveElementWalkingVisitor() {
                })));
        final long methodWalk = onPooledThread(() -> forEachFile(psiManager, file -> {
            for (PsiMethod method : FileElements.of(file).methods()) {
                method.accept(new JavaRecursiveElementWalkingVisitor() {
                });
            }
        }));
        final long recursiveWalk = onPooledThread(() -> forEachFile(psiManager,
                file -> file.accept(new JavaRecursiveElementVisitor() {
                })));
        final JavaElementVisitor[] empty = new JavaElementVisitor[metrics];
        for (int i = 0; i < metrics; i++) {
            empty[i] = new JavaElementVisitor() {
            };
        }
        final long shared = onPooledThread(() -> forEachFile(psiManager,
                file -> file.accept(new JavaRecursiveElementWalkingVisitor() {
                    @Override
                    public void visitElement(@NotNull PsiElement element) {
                        for (JavaElementVisitor visitor : empty) {
                            element.accept(visitor);
                        }
                        super.visitElement(element);
                    }
                })));
        line("");
        line("Empty JavaRecursiveElementWalkingVisitor over every file: %d ms", fileWalk);
        line("Empty JavaRecursiveElementWalkingVisitor over every method of FileElements: %d ms", methodWalk);
        line("Empty JavaRecursiveElementVisitor over every file: %d ms", recursiveWalk);
        line("One walking visitor that hands each element to %d empty visitors: %d ms", metrics, shared);
    }

    private void forEachFile(PsiManager psiManager, java.util.function.Consumer<PsiFile> work) {
        for (VirtualFile file : corpusFiles) {
            ReadAction.runBlocking(() -> work.accept(psiManager.findFile(file)));
        }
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

    private static long onPooledThread(Runnable work) {
        final CompletableFuture<Long> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                final long start = System.nanoTime();
                ProgressManager.getInstance().runProcess(work, new EmptyProgressIndicator());
                future.complete((System.nanoTime() - start) / 1_000_000);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 3_600_000);
    }

    private static long gcMillis() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(GarbageCollectorMXBean::getCollectionTime).sum();
    }

    private static long gcCount() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(GarbageCollectorMXBean::getCollectionCount).sum();
    }

    private void line(String format, Object... args) {
        report.append(String.format(Locale.ROOT, format, args)).append('\n');
    }
}
