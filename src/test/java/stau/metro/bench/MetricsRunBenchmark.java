package stau.metro.bench;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Aggregation;
import stau.metro.core.ClassMeasure;
import stau.metro.core.MethodMeasure;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.profile.QuickHealthCheckProfile;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.testutil.BackgroundRun;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * Times a metrics run of the full profile (every registered metric) and of the quick health check over a fixed
 * corpus: the sources of three open source libraries pinned by version in build.gradle.kts, one module each. Each
 * profile runs once to warm up and then five times; the report gives the median and the extremes. Then come the cost
 * of an empty traversal and one more timed run of each profile, which splits its time by metric and phase. Before
 * every run the PSI caches are dropped, so every run parses and resolves the files again, as the first run after
 * opening a project does.
 * <p>
 * Run with {@code ./gradlew test -Pbenchmark=true} (20 to 30 minutes). Everything goes to build/benchmark:
 * metrics-run.txt (the report, also on the standard output), by-metric-*.tsv (every metric, slowest first: total and
 * processFile ms) and value-digests.tsv (a digest of the values of each metric in the timed full run: an optimization
 * must leave the file unchanged). The plain test task leaves this class out.
 */
public class MetricsRunBenchmark extends LightJavaCodeInsightFixtureTestCase {

    private static final List<String> LIBRARIES = List.of("guava", "commons-math3", "commons-collections4");
    private static final int WARMUP_RUNS = 1;
    private static final int MEASURED_RUNS = 5;
    private static final int TOP_METRICS = 30;
    private static final Path REPORT = Path.of("build", "benchmark", "metrics-run.txt");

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

    private final StringBuilder report = new StringBuilder();
    private final List<VirtualFile> corpusFiles = new ArrayList<>();
    // every run also records the files it traverses: a run that does not traverse exactly the corpus is reported
    private final FileRecorder traversed = new FileRecorder();
    private int runs = 0;
    private int odd = 0;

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
                    final VirtualFile root = sourceRoot(library);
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

    private static VirtualFile sourceRoot(String library) {
        return VirtualFileManager.getInstance().findFileByUrl("temp:///" + sourceRootName(library));
    }

    public void testFullAndQuickProfiles() throws IOException {
        final String corpusProperty = System.getProperty("stau.benchmark.corpus");
        assertNotNull("Run with ./gradlew test -Pbenchmark=true", corpusProperty);
        final int files = copyCorpus(Path.of(corpusProperty));

        final List<Metric> all = CatalogTestSupport.builtInMetrics().stream()
                .sorted(Comparator.comparing(Metric::getId))
                .toList();
        final Set<String> quickIds = QuickHealthCheckProfile.create(all).getMetricIds();
        final List<Metric> quick = all.stream().filter(metric -> quickIds.contains(metric.getId())).toList();

        line("Corpus: %d Java files in %d modules (%s)", files, LIBRARIES.size(), String.join(", ", LIBRARIES));
        line("JVM: %s, max heap %d MB, %d processors", System.getProperty("java.vm.version"),
                Runtime.getRuntime().maxMemory() / (1024 * 1024), Runtime.getRuntime().availableProcessors());
        line("Runs per profile: %d warm-up, %d measured; PSI caches dropped before every run", WARMUP_RUNS,
                MEASURED_RUNS);
        line("");
        line("Traversed files: every run is checked against the corpus; an odd run lists its files in "
                + "traversed-<n>.txt");
        measure("Full profile", all);
        measure("Quick health check", quick);
        walk();
        writeValueDigests(breakdown("full profile", all));
        breakdown("quick health check", quick);
        line("");
        line("Runs that did not traverse exactly the %d corpus files: %d of %d", files, odd, runs);

        System.out.println(report);
        write(REPORT.getFileName().toString(), report);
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

    private void measure(String name, List<Metric> metrics) {
        for (int i = 0; i < WARMUP_RUNS; i++) {
            run(metrics, new MetricsRun());
        }
        final long[] millis = new long[MEASURED_RUNS];
        for (int i = 0; i < MEASURED_RUNS; i++) {
            millis[i] = run(metrics, new MetricsRun());
        }
        final long[] sorted = millis.clone();
        Arrays.sort(sorted);
        line("%s (%d metrics): median %d ms, min %d ms, max %d ms; runs %s", name, metrics.size(),
                sorted[MEASURED_RUNS / 2], sorted[0], sorted[MEASURED_RUNS - 1], Arrays.toString(millis));
    }

    /** One run of the metrics into {@code run}, with cold PSI caches; returns its wall-clock time in milliseconds. */
    private long run(List<Metric> metrics, MetricsRun run) {
        WriteAction.run(() -> PsiManager.getInstance(getProject()).dropPsiCaches());
        System.gc();
        final List<Metric> recorded = new ArrayList<>(metrics);
        recorded.add(traversed);
        final List<Metric> enabled = MetricsRunner.enabledMetrics(BackgroundRun.enabledProfile("benchmark", recorded));
        final boolean dumb = DumbService.isDumb(getProject());
        traversed.files.clear();
        final long millis = onPooledThread(() -> new MetricsRunner(getProject(), new AnalysisScope(getProject()))
                .calculateMetrics(enabled, run));
        checkTraversal(++runs, dumb);
        return millis;
    }

    // a run must traverse each corpus file once, and nothing else
    private void checkTraversal(int number, boolean dumb) {
        final List<String> expected = corpusFiles.stream().map(VirtualFile::getUrl).sorted().toList();
        // by url, the first field: the identity of a virtual file changes from one run to the next
        final List<String> actual = traversed.files.stream()
                .map(line -> line.substring(0, line.indexOf('\t')))
                .sorted()
                .toList();
        if (actual.equals(expected)) {
            return;
        }
        odd++;
        line("Run %d traversed %d files instead of %d (dumb mode at its start: %b); see traversed-%d.txt", number,
                actual.size(), expected.size(), dumb, number);
        try {
            write("traversed-" + number + ".txt", String.join("\n", traversed.files) + "\n");
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    // the url, the file system and the identity of the virtual file: two virtual files of one path tell apart in the
    // list of an odd run
    private static String describe(VirtualFile file) {
        return file.getUrl() + '\t' + file.getFileSystem().getClass().getSimpleName() + '\t'
                + Integer.toHexString(System.identityHashCode(file));
    }

    /** Runs the work under a progress indicator on a pooled thread, as a background task does; returns its ms. */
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

    // the cost of a traversal that does nothing: one empty Java visitor over every file, with cold and warm PSI
    private void walk() {
        WriteAction.run(() -> PsiManager.getInstance(getProject()).dropPsiCaches());
        final long cold = onPooledThread(this::walkCorpus);
        final long warm = onPooledThread(this::walkCorpus);
        line("");
        line("Empty Java visitor over every file: %d ms after dropping the PSI caches (parse + walk), %d ms again "
                + "(walk only)", cold, warm);
    }

    private void walkCorpus() {
        final PsiManager psiManager = PsiManager.getInstance(getProject());
        for (VirtualFile file : corpusFiles) {
            ReadAction.runBlocking(() -> psiManager.findFile(file).accept(new JavaRecursiveElementVisitor() {
            }));
        }
    }

    // a timed run: where the time of a run goes, by metric and by phase; returns the values of the run
    private MetricsRun breakdown(String name, List<Metric> metrics) throws IOException {
        final List<TimedMetric> timed = metrics.stream().map(TimedMetric::new).toList();
        final MetricsRun run = new MetricsRun();
        final long total = run(new ArrayList<>(timed), run);
        final long[] phases = new long[TimedMetric.PHASES];
        for (TimedMetric metric : timed) {
            for (int i = 0; i < phases.length; i++) {
                phases[i] += metric.nanos[i];
            }
        }
        final long inCalculators = Arrays.stream(phases).sum();
        line("");
        line("Timed run of the %s: %d ms; in metrics %d ms (inputs %d, start %d, processFile %d, "
                        + "finish %d); outside them (traversal, read actions) %d ms",
                name, total, millis(inCalculators),
                millis(phases[TimedMetric.INPUTS]),
                millis(phases[TimedMetric.BEGIN]), millis(phases[TimedMetric.PROCESS]),
                millis(phases[TimedMetric.END]), total - millis(inCalculators));
        line("First metric of the run, which parses each file: %s", timed.getFirst().getId());
        line("Top %d metrics by time in their computation (ms: total = inputs + start + processFile + finish):",
                TOP_METRICS);
        final List<TimedMetric> slowestFirst = timed.stream()
                .sorted(Comparator.comparingLong(TimedMetric::total).reversed())
                .toList();
        slowestFirst.stream()
                .limit(TOP_METRICS)
                .forEach(metric -> line("  %6d = %5d + %4d + %6d + %5d  %s (%s)", millis(metric.total()),
                        millis(metric.nanos[TimedMetric.INPUTS]),
                        millis(metric.nanos[TimedMetric.BEGIN]), millis(metric.nanos[TimedMetric.PROCESS]),
                        millis(metric.nanos[TimedMetric.END]), metric.getId(), metric.getLevel().exportName()));
        // every metric, slowest first, in a file of its own
        final StringBuilder byMetric = new StringBuilder();
        slowestFirst.forEach(metric -> byMetric.append(String.format(Locale.ROOT, "%d\t%d\t%s\t%s%n",
                millis(metric.total()), millis(metric.nanos[TimedMetric.PROCESS]), metric.getId(),
                metric.getLevel().exportName())));
        write("by-metric-" + name.replace(' ', '-') + ".tsv", byMetric);
        line("Time by level (ms):");
        for (MetricLevel level : MetricLevel.values()) {
            final List<TimedMetric> ofLevel = timed.stream().filter(m -> m.getLevel() == level).toList();
            line("  %-10s %6d  (%d metrics)", level.exportName(),
                    millis(ofLevel.stream().mapToLong(TimedMetric::total).sum()), ofLevel.size());
        }
        return run;
    }

    /**
     * One line per metric: its id, how many values it has and a SHA-256 of them (measured object, numerator and
     * denominator, sorted), so that two versions of the plugin can be compared over the whole corpus by diffing the
     * file, without keeping a million values.
     */
    private static void writeValueDigests(MetricsRun run) throws IOException {
        final List<String> digests = new ArrayList<>();
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult result = run.getResults(level);
            for (Metric metric : result.getMetrics()) {
                if (metric instanceof FileRecorder) {
                    continue;
                }
                final List<String> values = new ArrayList<>();
                for (String measured : result.getMeasuredObjects()) {
                    final MetricsResult.Fraction fraction = result.getFractionForMetric(metric, measured);
                    if (fraction != null) {
                        values.add(measured + '\t' + fraction.numerator() + '\t' + fraction.denominator());
                    }
                }
                values.sort(Comparator.naturalOrder());
                digests.add(metric.getId() + '\t' + values.size() + '\t' + sha256(String.join("\n", values)));
            }
        }
        digests.sort(Comparator.naturalOrder());
        write("value-digests.tsv", String.join("\n", digests) + "\n");
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static void write(String name, CharSequence text) throws IOException {
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT.resolveSibling(name), text, StandardCharsets.UTF_8);
    }

    private static long millis(long nanos) {
        return nanos / 1_000_000;
    }

    private void line(String format, Object... args) {
        report.append(String.format(Locale.ROOT, format, args)).append('\n');
    }

    /** Not a metric: an accumulator that records the files a run traverses, in order, and reports nothing. */
    private static final class FileRecorder implements Metric {

        private final List<String> files = new ArrayList<>();

        @Override
        public @NotNull String getId() {
            return "bench.traversed-files";
        }

        @Override
        public @NotNull String getDisplayName() {
            return getId();
        }

        @Override
        public @NotNull String getAbbreviation() {
            return getId();
        }

        @Override
        public @NotNull MetricLevel getLevel() {
            return MetricLevel.PROJECT;
        }

        @Override
        public @NotNull Aggregation getAggregation() {
            return Aggregation.SUM;
        }

        @Override
        public boolean isRecursive() {
            return false;
        }

        @Override
        public @NotNull MetricComputation createComputation() {
            return new RunAccumulator() {
                @Override
                public void start(@NotNull RunContext context) {
                }

                @Override
                public void processFile(@NotNull PsiFile file) {
                    files.add(describe(file.getVirtualFile()) + '\t' + file.getClass().getSimpleName());
                }

                @Override
                public void finish(@NotNull ResultSink sink) {
                }
            };
        }
    }

    /**
     * A metric whose computation adds up the time it spends in each phase of the run: its declared inputs; the
     * start of an accumulator; processFile (with the commit and rollback of the changes of each step), or every call
     * of a measure; the finish of an accumulator.
     */
    private static final class TimedMetric implements Metric {

        static final int BEGIN = 0;
        static final int PROCESS = 1;
        static final int END = 2;
        static final int INPUTS = 3;
        static final int PHASES = 4;

        private final Metric metric;
        private final long[] nanos = new long[PHASES];
        // one input of its own, which computes those of the metric so that their time is counted apart (an input that
        // another metric of the run computed first costs nothing here)
        private final List<RunInput<?>> inputs;

        TimedMetric(Metric metric) {
            this.metric = metric;
            inputs = metric.getInputs().isEmpty() ? List.of() : List.of(RunInput.of("timed " + metric.getId(),
                    context -> {
                        time(INPUTS, () -> metric.getInputs().forEach(context::get));
                        return Boolean.TRUE;
                    }));
        }

        long total() {
            return Arrays.stream(nanos).sum();
        }

        @Override
        public @NotNull String getId() {
            return metric.getId();
        }

        @Override
        public @NotNull String getDisplayName() {
            return metric.getDisplayName();
        }

        @Override
        public @NotNull String getAbbreviation() {
            return metric.getAbbreviation();
        }

        @Override
        public @NotNull MetricLevel getLevel() {
            return metric.getLevel();
        }

        @Override
        public @NotNull Aggregation getAggregation() {
            return metric.getAggregation();
        }

        @Override
        public boolean isRecursive() {
            return metric.isRecursive();
        }

        @Override
        public @NotNull List<RunInput<?>> getInputs() {
            return inputs;
        }

        @Override
        public @NotNull MetricComputation createComputation() {
            return switch (metric.createComputation()) {
                case MethodMeasure measure -> (MethodMeasure) (method, context, out) ->
                        time(PROCESS, () -> measure.measure(method, context, out));
                case ClassMeasure measure -> (ClassMeasure) (aClass, context, out) ->
                        time(PROCESS, () -> measure.measure(aClass, context, out));
                case RunAccumulator accumulator -> new RunAccumulator() {
                    @Override
                    public void start(@NotNull RunContext context) {
                        time(BEGIN, () -> accumulator.start(context));
                    }

                    @Override
                    public void processFile(@NotNull PsiFile file) {
                        time(PROCESS, () -> accumulator.processFile(file));
                    }

                    @Override
                    public void finish(@NotNull ResultSink sink) {
                        time(END, () -> accumulator.finish(sink));
                    }

                    // the changes of a step are kept apart until it completes: part of the cost of the file
                    @Override
                    public void commit() {
                        time(PROCESS, accumulator::commit);
                    }

                    @Override
                    public void rollback() {
                        time(PROCESS, accumulator::rollback);
                    }
                };
            };
        }

        private void time(int phase, Runnable step) {
            final long start = System.nanoTime();
            try {
                step.run();
            } finally {
                nanos[phase] += System.nanoTime() - start;
            }
        }
    }
}
