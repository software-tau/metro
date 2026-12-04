package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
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
import java.util.concurrent.atomic.AtomicInteger;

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
