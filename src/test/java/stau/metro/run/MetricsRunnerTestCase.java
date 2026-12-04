package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ex.ApplicationManagerEx;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ui.EDT;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.TestMetric;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public abstract class MetricsRunnerTestCase extends MetricTestCase {

    enum Step { NONE, PREPARE, BEGIN, FILE, END, THROW_PCE, THROW_PCE_IN_PREPARE, CANCEL, CREATE, YIELD, WAIT_FOR_WRITE,
        NO_VALUES, STACK_OVERFLOW, LINKAGE, OUT_OF_MEMORY }

    // the indicator of the Task, which a user's cancel reaches; the one seen from a file is a per-file wrapper
    static volatile ProgressIndicator runIndicator;

    @Override
    protected void tearDown() throws Exception {
        try {
            runIndicator = null;
        } finally {
            super.tearDown();
        }
    }

    Future<?> startInBackground(MetricsProfile profile, AnalysisScope scope, MetricsRun run) {
        return BackgroundRun.start(getProject(), scope, profile, run, indicator -> runIndicator = indicator);
    }

    MetricsRun calculateInBackground(MetricsProfile profile, AnalysisScope scope) {
        final MetricsRun run = new MetricsRun();
        final Future<?> future = startInBackground(profile, scope, run);
        PlatformTestUtil.waitForFuture(future, 60_000);
        return run;
    }

    static MetricsProfile profile(Metric... metrics) {
        return BackgroundRun.enabledProfile("probe", metrics);
    }

    static Double value(MetricsRun run, MetricLevel level, Metric metric, String measured) {
        return run.getResults(level).getValueForMetric(metric, measured);
    }

    // A metric of any level whose computation the test supplies; its display name is its id, so that the order of a
    // profile does not depend on the bundles
    static TestMetric formProbe(String id, MetricLevel level, Supplier<MetricComputation> computation) {
        return new TestMetric(id, id, id, level).computation(computation);
    }

    static final class ProbeMetric extends TestMetric {

        private final Step failAt;
        ProbeAccumulator last;
        List<String> events;
        CountDownLatch entered;

        ProbeMetric(String id, Step failAt, RunInput<?>... inputs) {
            super(id, id, id, MetricLevel.PROJECT);
            this.failAt = failAt;
            final List<RunInput<?>> all = new ArrayList<>(List.of(inputs));
            // the step before the run starts, in the thread of the run and without a read action
            all.add(RunInput.of(id + ".prepare", context -> {
                last.readAccessInPrepare = ApplicationManager.getApplication().isReadAccessAllowed();
                if (failAt == Step.THROW_PCE_IN_PREPARE) {
                    throw new ProcessCanceledException();
                }
                if (failAt == Step.PREPARE) {
                    throw new IllegalStateException("probe");
                }
                return id;
            }));
            inputs(all.toArray(new RunInput<?>[0]));
        }

        @Override
        public @NotNull MetricComputation createComputation() {
            if (failAt == Step.CREATE) {
                throw new IllegalStateException("probe");
            }
            last = new ProbeAccumulator(this, failAt);
            last.probe = this;
            return last;
        }
    }

    static final class ProbeAccumulator implements RunAccumulator {

        private final Metric metric;
        private final Step failAt;
        private Project project;
        ProbeMetric probe;
        int files;
        // the files processed, in order, by the steps that count them
        final List<String> fileNames = new ArrayList<>();
        boolean readAccessInPrepare;
        boolean readAccessInBegin;
        boolean readAccessInEnd;
        boolean onEdt;
        boolean ended;

        ProbeAccumulator(Metric metric, Step failAt) {
            this.metric = metric;
            this.failAt = failAt;
        }

        @Override
        public void start(RunContext context) {
            readAccessInBegin = ApplicationManager.getApplication().isReadAccessAllowed();
            onEdt = EDT.isCurrentThreadEdt();
            project = context.getProject();
            if (failAt == Step.BEGIN) {
                throw new IllegalStateException("probe");
            }
        }

        @Override
        public void processFile(PsiFile file) {
            if (failAt == Step.THROW_PCE) {
                throw new ProcessCanceledException();
            }
            if (failAt == Step.YIELD) {
                probe.events.add("start " + file.getName());
                if (probe.entered.getCount() > 0) {
                    // the first attempt at the first file checks for cancellation until the write action that the
                    // test starts cancels it; the deadline keeps a broken test from hanging the build
                    probe.entered.countDown();
                    final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    while (System.nanoTime() < deadline) {
                        ProgressManager.checkCanceled();
                        Thread.onSpinWait();
                    }
                }
                fileNames.add(file.getName());
                files++;
                probe.events.add("end " + file.getName());
                return;
            }
            if (failAt == Step.WAIT_FOR_WRITE) {
                fileNames.add(file.getName());
                files++;
                if (files == 1) {
                    probe.entered.countDown();
                    // the deadline keeps a broken test from hanging the build
                    final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    while (!ApplicationManagerEx.getApplicationEx().isWriteActionPending()
                            && System.nanoTime() < deadline) {
                        Thread.onSpinWait();
                    }
                    // a read action that yields to the write action is cancelled shortly after: given time to be
                    final ProgressIndicator indicator = ProgressManager.getGlobalProgressIndicator();
                    final long cancelDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
                    while (indicator != null && !indicator.isCanceled() && System.nanoTime() < cancelDeadline) {
                        Thread.onSpinWait();
                    }
                }
                return;
            }
            if (failAt == Step.CANCEL) {
                files++;
                runIndicator.cancel();
                return;
            }
            if (failAt == Step.FILE && file.getName().startsWith("Bad")) {
                throw new IllegalStateException("probe");
            }
            if (file.getName().startsWith("Bad")) {
                switch (failAt) {
                    case STACK_OVERFLOW -> throw new StackOverflowError("probe");
                    case LINKAGE -> throw new NoClassDefFoundError("probe");
                    case OUT_OF_MEMORY -> throw new OutOfMemoryError("probe");
                    default -> {
                    }
                }
            }
            fileNames.add(file.getName());
            files++;
        }

        @Override
        public void finish(ResultSink sink) {
            ended = true;
            readAccessInEnd = ApplicationManager.getApplication().isReadAccessAllowed();
            if (failAt == Step.END) {
                throw new IllegalStateException("probe");
            }
            if (failAt != Step.NO_VALUES) {
                sink.record(metric, project, files);
            }
        }
    }

    static final class DependentsProbe extends TestMetric {

        DependencyMap map;
        Set<String> dependenciesOfB;

        DependentsProbe(String id) {
            super(id, id, id, MetricLevel.PROJECT);
            inputs(DependencyMap.INPUT);
        }

        @Override
        public @NotNull MetricComputation createComputation() {
            return new RunAccumulator() {
                private RunContext context;

                @Override
                public void start(@NotNull RunContext context) {
                    this.context = context;
                }

                @Override
                public void processFile(@NotNull PsiFile file) {
                }

                @Override
                public void finish(@NotNull ResultSink sink) {
                    final PsiClass b = JavaPsiFacade.getInstance(context.getProject())
                            .findClass("p.B", GlobalSearchScope.allScope(context.getProject()));
                    map = context.get(DependencyMap.INPUT);
                    dependenciesOfB = map.calculateDependencies(b).stream()
                            .map(PsiClass::getQualifiedName).collect(Collectors.toSet());
                    sink.record(DependentsProbe.this, context.getProject(), 1);
                }
            };
        }
    }
}
