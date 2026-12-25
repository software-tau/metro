package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.BackgroundRun;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class MetricsRunnerProgressTest extends MetricsRunnerTestCase {

    public void testTheBarCountsOnlyTheFilesTheRunVisitsAndEndsAtOne() throws IOException {
        final PsiFile a = myFixture.addClass("package p; public class A {}").getContainingFile();
        myFixture.addClass("package p; public class B { A a; }");
        addBinaryFile(a);
        final RecordingIndicator indicator = new RecordingIndicator();

        run(indicator, new AnalysisScope(getProject()), profile(new ProbeMetric("Counter", Step.NONE)));

        // the binary file of the scope is not visited, so it is not counted: two files, two steps
        assertEquals(List.of(0.0, 0.5, 1.0, 1.0), indicator.fractions);
        assertFalse(indicator.indeterminate);
    }

    public void testARunWithNoFileToVisitEndsAtOne() throws IOException {
        final PsiFile a = myFixture.addClass("package p; public class A {}").getContainingFile();
        final VirtualFile bin = addBinaryFile(a);
        final RecordingIndicator indicator = new RecordingIndicator();

        run(indicator, new AnalysisScope(getProject(), List.of(bin)), profile(new ProbeMetric("Counter", Step.NONE)));

        assertEquals(1.0, indicator.fractions.getLast());
    }

    public void testListingPreparingAndCollectingShowTheirOwnTextWithoutAFraction() {
        myFixture.addClass("class A {}");
        final RecordingIndicator indicator = new RecordingIndicator();

        run(indicator, new AnalysisScope(getProject()), profile(new ProbeMetric("Counter", Step.NONE)));

        assertEquals(List.of(
                "listing:true",
                "preparing:true",
                "scanning:false",
                "collecting:true"), indicator.phases);
    }

    // It said that it built the dependencies of the first file for as long as the indexing took
    public void testWaitingForTheIndexingSaysSo() {
        myFixture.addClass("class A {}");
        final String waiting = MetroBundle.message("ui.progress.waiting-for-indexing");
        final EmptyProgressIndicator indicator = new EmptyProgressIndicator() {
            private volatile String text = "";

            @Override
            public void setText(String text) {
                this.text = text;
            }

            @Override
            public String getText() {
                return text;
            }
        };
        indicator.setText("doing");
        final DumbModeTestUtils.EternalTaskShutdownToken token =
                DumbModeTestUtils.startEternalDumbModeTask(getProject());
        final Future<String> done;
        try {
            done = ApplicationManager.getApplication().executeOnPooledThread(() -> ProgressManager.getInstance()
                    .runProcess(() -> SmartReadAction.compute(getProject(), indicator::getText), indicator));
            PlatformTestUtil.waitWithEventsDispatching("The progress does not say that it waits",
                    () -> waiting.equals(indicator.getText()), 20);
        } finally {
            DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
        }
        assertEquals("what it was doing", "doing", PlatformTestUtil.waitForFuture(done, 20_000));
    }

    // It is the platform that waits then, before each file, not the run
    public void testAnIndexingThatStartsWhileTheFilesAreListedSaysSo() {
        myFixture.addClass("class A {}");
        final RecordingIndicator indicator = new RecordingIndicator();
        final AtomicReference<DumbModeTestUtils.EternalTaskShutdownToken> token = new AtomicReference<>();
        final AnalysisScope scope = new AnalysisScope(getProject()) {
            @Override
            public void accept(@NotNull PsiElementVisitor visitor) {
                ApplicationManager.getApplication().invokeAndWait(
                        () -> token.set(DumbModeTestUtils.startEternalDumbModeTask(getProject())));
                super.accept(visitor);
            }
        };
        final Future<?> run = BackgroundRun.start(getProject(), scope,
                profile(new ProbeMetric("Counter", Step.NONE)), new MetricsRun(), indicator, ignored -> { });
        try {
            PlatformTestUtil.waitWithEventsDispatching("The progress does not say that it waits",
                    () -> List.of("listing:true", "waiting:true").equals(indicator.phases), 20);
        } finally {
            if (token.get() != null) {
                DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token.get());
            }
            PlatformTestUtil.waitForFuture(run, 60_000);
        }

        assertEquals(List.of("listing:true", "waiting:true", "listing:true", "preparing:true", "scanning:false",
                "collecting:true"), indicator.phases);
    }

    public void testTheScopeIsTraversedOnce() {
        myFixture.addClass("package p; public class A {}");
        myFixture.addClass("package p; public class B { A a; }");
        final AtomicInteger traversals = new AtomicInteger();
        final AtomicInteger counts = new AtomicInteger();
        final AnalysisScope scope = new AnalysisScope(getProject()) {
            @Override
            public boolean accept(@NotNull Processor<? super VirtualFile> processor) {
                traversals.incrementAndGet();
                return super.accept(processor);
            }

            @Override
            public int getFileCount() {
                counts.incrementAndGet();
                return super.getFileCount();
            }
        };

        // the dependency map is an input that needs the files of the scope too
        run(new RecordingIndicator(), scope,
                profile(ClassMetrics.NUM_DEPENDENTS, new ProbeMetric("Counter", Step.NONE)));

        assertEquals(1, traversals.get());
        assertEquals(0, counts.get());
    }

    private void run(RecordingIndicator indicator, AnalysisScope scope, MetricsProfile profile) {
        PlatformTestUtil.waitForFuture(
                BackgroundRun.start(getProject(), scope, profile, new MetricsRun(), indicator, ignored -> { }),
                60_000);
    }

    private VirtualFile addBinaryFile(PsiFile sibling) throws IOException {
        return WriteAction.computeAndWait(() -> {
            final VirtualFile file = sibling.getVirtualFile().getParent().createChildData(this, "data.bin");
            file.setBinaryContent(new byte[]{0, 1, 2, 3, (byte) 0xFF});
            return file;
        });
    }

    // Records what the run tells the indicator: the fractions, and for each phase its text and whether the bar was
    // indeterminate when the text was set
    private static final class RecordingIndicator extends EmptyProgressIndicator {

        final List<Double> fractions = Collections.synchronizedList(new ArrayList<>());
        final List<String> phases = Collections.synchronizedList(new ArrayList<>());
        volatile boolean indeterminate = false;

        @Override
        public void setIndeterminate(boolean indeterminate) {
            this.indeterminate = indeterminate;
        }

        @Override
        public boolean isIndeterminate() {
            return indeterminate;
        }

        @Override
        public void setFraction(double fraction) {
            fractions.add(fraction);
        }

        @Override
        public void setText(String text) {
            final String phase;
            if (text.equals(MetroBundle.message("ui.progress.listing-files"))) {
                phase = "listing";
            } else if (text.equals(MetroBundle.message("ui.progress.waiting-for-indexing"))) {
                phase = "waiting";
            } else if (text.equals(MetroBundle.message("ui.progress.preparing"))) {
                phase = "preparing";
            } else if (text.equals(MetroBundle.message("ui.progress.collecting-results"))) {
                phase = "collecting";
            } else {
                phase = "scanning";
            }
            // one entry per phase: the scanning text changes with each file
            if (phases.isEmpty() || !phases.getLast().startsWith(phase)) {
                phases.add(phase + ":" + indeterminate);
            }
        }
    }
}
