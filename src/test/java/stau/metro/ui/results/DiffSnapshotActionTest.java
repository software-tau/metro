package stau.metro.ui.results;

import junit.framework.TestCase;
import stau.metro.run.MetricsRun;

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

    public void testUnknownNamesShowAQuestionMark() {
        final String message = DiffSnapshotAction.otherOriginMessage(run(null, null), run("S", "P"));
        assertTrue(message, message.contains("?"));
    }
}
