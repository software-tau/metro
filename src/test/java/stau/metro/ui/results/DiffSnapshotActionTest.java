package stau.metro.ui.results;

import junit.framework.TestCase;
import stau.metro.i18n.StauLocale;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;
import stau.metro.run.SnapshotReading;
import stau.metro.testutil.Tooltips;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.IntStream;

public class DiffSnapshotActionTest extends TestCase {

    private static MetricsRun run(String scope, String project) {
        final MetricsRun run = new MetricsRun();
        run.setScopeName(scope);
        run.setProjectName(project);
        return run;
    }

    // The balloon reads HTML, and the names come from a file that may have been edited
    public void testNamesFromTheSnapshotFileAreEscaped() {
        final String message = DiffSnapshotAction.otherOriginMessage(run("Current", "Mine"),
                run("<a href=\"http://x\">scope</a>", "R&D <b>x</b>"));
        assertFalse(message, message.contains("<a href"));
        assertFalse(message, message.contains("<b>"));
        assertTrue(message, message.contains("&lt;a href=&quot;http://x&quot;&gt;scope&lt;/a&gt;"));
        assertTrue(message, message.contains("R&amp;D &lt;b&gt;x&lt;/b&gt;"));
    }

    public void testNamesOfTheCurrentRunAreEscaped() {
        final String message = DiffSnapshotAction.otherOriginMessage(run("A<B", "R&D"), run("S", "P"));
        assertTrue(message, message.contains("A&lt;B"));
        assertTrue(message, message.contains("R&amp;D"));
    }

    // MTR-192: a snapshot of the files changed since a reference says so in the balloon, with the reference escaped
    public void testAPartialSnapshotIsSaidToCoverOnlyTheFilesChangedSinceItsReference() {
        final MetricsRun snapshot = run("S", "P");
        snapshot.setScopeKey("changed:feature/<b>x</b>:project");
        final String message = DiffSnapshotAction.partialSnapshotMessage(snapshot);
        assertTrue(message, message.contains("feature/&lt;b&gt;x&lt;/b&gt;"));
        assertFalse(message, message.contains("<b>"));
    }

    public void testUnknownNamesShowAQuestionMark() {
        final String message = DiffSnapshotAction.otherOriginMessage(run(null, null), run("S", "P"));
        assertTrue(message, message.contains("?"));
    }

    private static SnapshotReading reading(List<String> unknown, int unidentified, Map<String, Integer> discarded) {
        return new SnapshotReading(new MetricsRun(), null, null, unknown, unidentified, discarded);
    }

    public void testACompleteReadingHasNoMessages() {
        assertEquals(List.of(), DiffSnapshotAction.readingMessages(reading(List.of(), 0, Map.of())));
    }

    // The Kotlin-off scenario: the metrics of the language that is not enabled are named
    public void testUnknownMetricsAreNamedAndEscaped() {
        final List<String> messages = DiffSnapshotAction.readingMessages(
                reading(List.of("kotlin.a", "kotlin.<b>"), 0, Map.of()));
        assertEquals(1, messages.size());
        assertTrue(messages.get(0), messages.get(0).contains("kotlin.a, kotlin.&lt;b&gt;"));
        assertFalse(messages.get(0), messages.get(0).contains("<b>"));
    }

    public void testDiscardedValuesAreCountedPerMetricAndUnidentifiedEntriesToo() {
        final List<String> messages = DiffSnapshotAction.readingMessages(
                reading(List.of(), 2, new TreeMap<>(Map.of("m.x", 3, "m.y", 1))));
        assertEquals(2, messages.size());
        assertTrue(messages.get(0), messages.get(0).contains("2"));
        assertTrue(messages.get(1), messages.get(1).contains("m.x (3), m.y (1)"));
    }

    public void testALongListOfMetricsIsCut() {
        final List<String> ids = IntStream.range(0, 10).mapToObj(i -> "k." + i).toList();
        final String message = DiffSnapshotAction.readingMessages(reading(ids, 0, Map.of())).get(0);
        assertTrue(message, message.contains("k.5"));
        assertFalse(message, message.contains("k.6"));
        assertTrue(message, message.contains("4 more"));
    }

    public void testTheMessageOfAFutureFormatNamesTheFormats() {
        final SnapshotReading reading = new SnapshotReading(null, SnapshotReading.Failure.UNSUPPORTED_FORMAT, "7",
                List.of(), 0, Map.of());
        final String message = DiffSnapshotAction.failureMessage(reading, "/x/a.met", "snapshot.read.failed");
        assertTrue(message, message.contains("/x/a.met"));
        assertTrue(message, message.contains("format 7"));
        assertTrue(message, message.contains("format " + SnapshotFile.FORMAT));
    }

    // The dialog reads HTML, and the format is whatever the file says
    public void testTheMessageShowsThePathAndTheFormatAsTheyAre() {
        final String format = "<img src='x.png'>";
        final String message = DiffSnapshotAction.failureMessage(new SnapshotReading(null,
                SnapshotReading.Failure.UNSUPPORTED_FORMAT, format, List.of(), 0, Map.of()), "/x/a <b>&amp;</b>.met",
                "snapshot.read.failed");
        assertFalse(message, message.contains("<"));
        final String shown = Tooltips.shown(message);
        assertTrue(shown, shown.contains("/x/a <b>&amp;</b>.met"));
        assertTrue(shown, shown.contains("format " + format));
        final String unreadable = Tooltips.shown(DiffSnapshotAction.failureMessage(new SnapshotReading(null,
                SnapshotReading.Failure.UNREADABLE, null, List.of(), 0, Map.of()), "/x/a <b>&amp;</b>.met",
                "history.read.failed"));
        assertTrue(unreadable, unreadable.contains("/x/a <b>&amp;</b>.met"));
    }

    // The user chose the snapshot, so another one will do; the previous run is one of the history, which nobody chose
    public void testTheMessageOfAnUnreadableFileNamesItAndSaysWhatToDo() {
        final SnapshotReading reading = new SnapshotReading(null, SnapshotReading.Failure.UNREADABLE, null, List.of(), 0,
                Map.of());
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Could not read the snapshot /x/a.met. Choose a .met file written with Save Snapshot... or "
                            + "by the CI command.",
                    DiffSnapshotAction.failureMessage(reading, "/x/a.met", "snapshot.read.failed"));
            assertEquals("Could not read the previous run, saved in /x/a.met. To compare with the results you see now, "
                            + "use Recalculate and Compare.",
                    DiffSnapshotAction.failureMessage(reading, "/x/a.met", "history.read.failed"));
            return null;
        });
    }
}
