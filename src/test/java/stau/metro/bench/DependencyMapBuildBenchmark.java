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
import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiPackage;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.psi.ElementLocation;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/// Times the build of the dependency map ([DependencyMap#INPUT]) over the benchmark corpus (the sources of Guava,
/// Commons Math and Commons Collections, one module each), the part of a run that every dependency metric shares, and
/// prints a digest of what the map answers, so that two versions of the plugin can be compared: an optimization of the
/// build must leave the digest unchanged.
///
/// The build is timed with cold PSI caches (dropped before each run, as in the first run after opening a project) and
/// with warm ones (a second build right after). Each is the median of [#MEASURED_RUNS] runs after one warm-up, as wall
/// clock time and as CPU time of the thread that builds, which other load on the machine disturbs less.
///
/// Run with `./gradlew test -Pbenchmark=true --tests stau.metro.bench.DependencyMapBuildBenchmark`. The report goes to
/// the standard output and to `build/benchmark/dependency-map-build.txt`.
public class DependencyMapBuildBenchmark extends LightJavaCodeInsightFixtureTestCase {

    private static final List<String> LIBRARIES = List.of("guava", "commons-math3", "commons-collections4");
    private static final int MEASURED_RUNS = 5;
    private static final Path REPORT = Path.of("build", "benchmark", "dependency-map-build.txt");

    private static final LightProjectDescriptor LIBRARY_MODULES = new ProjectDescriptor(LanguageLevel.JDK_21) {
        @Override
        public void setUpProject(@NotNull Project project, @NotNull SetupHandler handler) throws Exception {
            super.setUpProject(project, handler);
            WriteAction.run(() -> {
                for (String library : LIBRARIES) {
                    final Module module = createModule(project, FileUtil.getTempDirectory() + "/" + library + ".iml");
                    createContentEntry(module, createSourceRoot(module, sourceRootName(library)));
                }
            });
        }
    };

    private final List<VirtualFile> corpusFiles = new ArrayList<>();

    private static String sourceRootName(String library) {
        return library + "_src";
    }

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return LIBRARY_MODULES;
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            // the temp dir fixture only cleans temp:///src
            WriteAction.runAndWait(() -> {
                for (String library : LIBRARIES) {
                    for (VirtualFile child : sourceRoot(library).getChildren()) {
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

    private static VirtualFile sourceRoot(String library) {
        return VirtualFileManager.getInstance().findFileByUrl("temp:///" + sourceRootName(library));
    }

    public void testBuildOfTheMapOverTheCorpus() throws IOException {
        final String corpusProperty = System.getProperty("stau.benchmark.corpus");
        assertNotNull("Run with ./gradlew test -Pbenchmark=true", corpusProperty);
        final int files = copyCorpus(Path.of(corpusProperty));

        final StringBuilder report = new StringBuilder();
        report.append(String.format(Locale.ROOT, "Corpus: %d Java files in %d modules (%s)%n", files,
                LIBRARIES.size(), String.join(", ", LIBRARIES)));
        report.append(String.format(Locale.ROOT, "JVM: %s, max heap %d MB, %d processors%n",
                System.getProperty("java.vm.version"), Runtime.getRuntime().maxMemory() / (1024 * 1024),
                Runtime.getRuntime().availableProcessors()));

        build();
        final long[] coldWall = new long[MEASURED_RUNS];
        final long[] coldCpu = new long[MEASURED_RUNS];
        final long[] warmWall = new long[MEASURED_RUNS];
        final long[] warmCpu = new long[MEASURED_RUNS];
        DependencyMap map = null;
        for (int i = 0; i < MEASURED_RUNS; i++) {
            WriteAction.run(() -> PsiManager.getInstance(getProject()).dropPsiCaches());
            System.gc();
            final Build cold = build();
            map = cold.map();
            coldWall[i] = cold.wallMillis();
            coldCpu[i] = cold.cpuMillis();
            final Build warm = build();
            warmWall[i] = warm.wallMillis();
            warmCpu[i] = warm.cpuMillis();
        }
        report.append(describe("Build with cold PSI caches, wall clock", coldWall));
        report.append(describe("Build with cold PSI caches, CPU of the thread", coldCpu));
        report.append(describe("Build with warm PSI caches, wall clock", warmWall));
        report.append(describe("Build with warm PSI caches, CPU of the thread", warmCpu));
        report.append(String.format(Locale.ROOT, "Digest of the map: %s%n", digest(map)));

        System.out.println(report);
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, report, StandardCharsets.UTF_8);
    }

    private int copyCorpus(Path corpus) throws IOException {
        for (String library : LIBRARIES) {
            final Path dir = corpus.resolve(library);
            assertTrue("Missing corpus directory " + dir, Files.isDirectory(dir));
            final VirtualFile root = sourceRoot(library);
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
        return corpusFiles.size();
    }

    private record Build(DependencyMap map, long wallMillis, long cpuMillis) {
    }

    // As a run builds it: in a pooled thread under a progress indicator, without read access
    private Build build() {
        final CompletableFuture<Build> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                final SimpleRunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
                final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
                final long cpuStart = threads.getCurrentThreadCpuTime();
                final long wallStart = System.nanoTime();
                final DependencyMap map = ProgressManager.getInstance()
                        .runProcess(() -> context.get(DependencyMap.INPUT), new EmptyProgressIndicator());
                future.complete(new Build(map, (System.nanoTime() - wallStart) / 1_000_000,
                        (threads.getCurrentThreadCpuTime() - cpuStart) / 1_000_000));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 3_600_000);
    }

    private static String describe(String name, long[] millis) {
        final long[] sorted = millis.clone();
        Arrays.sort(sorted);
        return String.format(Locale.ROOT, "%s: median %d ms, min %d ms, max %d ms; runs %s%n", name,
                sorted[sorted.length / 2], sorted[0], sorted[sorted.length - 1], Arrays.toString(millis));
    }

    // What the map answers for every named class of the corpus and every package: one line each, sorted
    private String digest(DependencyMap map) {
        final PsiManager psiManager = PsiManager.getInstance(getProject());
        final Set<String> lines = new TreeSet<>();
        ReadAction.runBlocking(() -> {
            for (VirtualFile file : corpusFiles) {
                psiManager.findFile(file).accept(new JavaRecursiveElementVisitor() {
                    @Override
                    public void visitClass(@NotNull PsiClass aClass) {
                        super.visitClass(aClass);
                        if (!map.isAnalysed(aClass)) {
                            return;
                        }
                        final PsiPackage aPackage = ElementLocation.packageOf(aClass);
                        lines.add("class " + name(aClass)
                                + " ->" + names(map.calculateDependencies(aClass))
                                + " <-" + names(map.calculateDependents(aClass))
                                + " pkg" + packageNames(map.calculatePackageDependencies(aClass))
                                + " pkg<-" + packageNames(map.calculatePackageDependents(aClass)));
                        if (aPackage != null) {
                            lines.add("package " + aPackage.getQualifiedName()
                                    + " ->" + packageNames(map.calculatePackageToPackageDependencies(aPackage))
                                    + " <-" + packageNames(map.calculatePackageToPackageDependents(aPackage)));
                        }
                    }
                });
            }
        });
        return lines.size() + " lines, SHA-256 " + sha256(String.join("\n", lines));
    }

    private static String name(PsiClass aClass) {
        final String name = aClass.getQualifiedName();
        return name != null ? name : String.valueOf(aClass.getName());
    }

    private static String names(Collection<PsiClass> classes) {
        return classes.stream().map(DependencyMapBuildBenchmark::name).sorted().toList().toString();
    }

    private static String packageNames(Collection<PsiPackage> packages) {
        return packages.stream().map(PsiPackage::getQualifiedName).sorted().toList().toString();
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
