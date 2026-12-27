package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.UIUtil;
import stau.metro.run.MetricsRun;
import stau.metro.settings.ExcludedCode;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.Tooltips;

import javax.swing.*;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

import static stau.metro.testutil.Languages.spanish;

/// What the results say of the code that the project excludes from the metrics.
public class ExcludedCodeNoticeTest extends MetricsViewTestCase {

    private static final ExcludedCode LEGACY = ExcludedCode.of(List.of("src/legacy"));

    private MetricsView view;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ExcludedPaths.set(getProject(), getTestRootDisposable(), "src/legacy");
        view = new MetricsView(getProject());
    }

    private void show(MetricsRun run) {
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
    }

    private static MetricsRun runWith(ExcludedCode excluded, int files) {
        final MetricsRun run = sampleRun();
        run.setExcluded(excluded, files);
        return run;
    }

    private String notice() {
        return view.getExcludedCodeNotice().text();
    }

    private ActionLink link() {
        return view.getMetricsDisplay().getSummaryPanel().excludedLink();
    }

    // How many there are is always so, and no news: a quiet link says it, not a notice
    public void testTheSummarySaysHowManyFilesWereLeftOut() {
        show(runWith(LEGACY, 1204));
        assertNull(notice());
        assertTrue(link().isVisible());
        assertEquals("Excluded files: 1,204", link().getText());
        assertEquals("""
                1,204 Java and Kotlin files were not measured, because the project excludes them from the metrics:
                src/legacy
                Click to edit the list.""", Tooltips.shown(link().getToolTipText()));

        show(runWith(LEGACY, 1));
        assertEquals("Excluded files: 1", link().getText());
        assertTrue(link().getToolTipText(), Tooltips.shown(link().getToolTipText())
                .startsWith("1 Java or Kotlin file was not measured, because the project excludes it from the metrics:"));

        show(runWith(LEGACY, 0));
        assertFalse(link().isVisible());
    }

    public void testALongListIsCutInTheTooltip() {
        show(runWith(ExcludedCode.of(IntStream.range(0, 13).mapToObj(i -> "src/old" + (char) ('a' + i)).toList()), 40));

        final List<String> lines = Tooltips.shown(link().getToolTipText()).lines().toList();
        assertEquals(13, lines.size());
        assertEquals("src/oldj", lines.get(10));
        assertEquals("… and 3 more", lines.get(11));
    }

    public void testTheLinkFollowsTheLanguage() {
        spanish(() -> {
            show(runWith(LEGACY, 55));
            assertEquals("Ficheros excluidos: 55", link().getText());
        });
    }

    // At once, without a new run: the values shown are of the list of before
    public void testAChangeOfTheListIsSaidUntilItIsTakenBack() {
        show(runWith(LEGACY, 3));

        ExcludedPaths.set(getProject(), getTestRootDisposable(), "src/legacy", "src/old");
        assertEquals("The list of code excluded from the metrics has changed since these results were calculated.",
                notice());
        assertEquals("Recalculate", view.getExcludedCodeNotice().link().getText());
        assertTrue("the results are still of the other list", Tooltips.shown(link().getToolTipText())
                .contains("src/legacy\nClick"));

        ExcludedPaths.set(getProject(), getTestRootDisposable(), "src/legacy");
        assertNull(notice());
    }

    public void testAnEntryThatIsNotAPathIsSaid() {
        ExcludedPaths.set(getProject(), getTestRootDisposable(), "/opt/old");
        show(runWith(ExcludedCode.of(List.of("/opt/old")), 0));

        assertEquals("The list of excluded code has entries that are not paths, which exclude nothing: /opt/old",
                notice());
        assertEquals("Edit the List...", view.getExcludedCodeNotice().link().getText());

        ExcludedPaths.set(getProject(), getTestRootDisposable(), "/opt/old", "src/old");
        assertEquals("one line at a time: a new run judges the list again", "Recalculate",
                view.getExcludedCodeNotice().link().getText());
    }

    public void testAComparisonWithAnotherListWarns() {
        final String warning = "The results compared with were measured with another list of excluded code.";
        show(runWith(LEGACY, 2));

        view.reloadAsDiff(runWith(LEGACY, 3), ComparisonNotice.Origin.PREVIOUS_RUN);
        ResultsUpdates.waitForShown();
        assertFalse(labels().stream().anyMatch(text -> text.contains(warning)));

        view.reloadAsDiff(runWith(ExcludedCode.NONE, 0), ComparisonNotice.Origin.PREVIOUS_RUN);
        ResultsUpdates.waitForShown();
        assertTrue(labels().toString(), labels().stream().anyMatch(text -> text.contains(warning)));
    }

    private List<String> labels() {
        return UIUtil.findComponentsOfType(Objects.requireNonNull(contentManager().getSelectedContent())
                        .getComponent(), JLabel.class).stream().filter(JLabel::isVisible)
                .map(JLabel::getText).filter(Objects::nonNull).toList();
    }
}
