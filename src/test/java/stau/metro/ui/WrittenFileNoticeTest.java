package stau.metro.ui;

import com.intellij.ide.actions.RevealFileAction;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.testutil.ShownBalloons;
import stau.metro.ui.WrittenFileNotice.Opening;

import javax.swing.JPanel;
import javax.swing.event.HyperlinkEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// CMP-05: an export that ends well says what it wrote, where, and how to get to it.
public class WrittenFileNoticeTest extends BasePlatformTestCase {

    public void testTheLinkOpensWhatCanBeLookedAtAndRevealsTheRest() {
        assertEquals(Opening.BROWSER, Opening.of(Path.of("/tmp/m.html")));
        assertEquals(Opening.BROWSER, Opening.of(Path.of("/tmp/m.HTML")));
        assertEquals(Opening.EDITOR, Opening.of(Path.of("/tmp/cc.png")));
        assertEquals(Opening.EDITOR, Opening.of(Path.of("/tmp/cc.svg")));
        final Opening other = RevealFileAction.isSupported() ? Opening.FILE_MANAGER : Opening.EDITOR;
        for (String name : List.of("m.csv", "m.xml", "m.json", "m.sarif", "m.sonar.json", "shop.met", "html")) {
            assertEquals(name, other, Opening.of(Path.of("/tmp", name)));
        }
    }

    public void testTheNoticeSaysWhatWasWrittenAndWhereInBothLanguages() {
        final Path file = Path.of("/reports/shop-metrics.html");
        final String path = FileUtil.toSystemDependentName("/reports/shop-metrics.html");

        assertEquals("Exported to " + path + ". <a href=\"open\">Open in Browser</a>",
                english(() -> WrittenFileNotice.html("export.done", file)));
        assertEquals("Exportado a " + path + ". <a href=\"open\">Abrir en el navegador</a>",
                spanish(() -> WrittenFileNotice.html("export.done", file)));
        assertEquals("Chart exported to " + FileUtil.toSystemDependentName("/reports/cc.png")
                        + ". <a href=\"open\">Open</a>",
                english(() -> WrittenFileNotice.html("charts.export.done", Path.of("/reports/cc.png"))));
        assertTrue(english(() -> WrittenFileNotice.html("snapshot.saved", Path.of("/reports/shop.met")))
                .startsWith("Snapshot saved in " + FileUtil.toSystemDependentName("/reports/shop.met") + ". <a"));
    }

    // The balloon reads HTML, and the names of the directories are those of the user
    public void testThePathIsShownAsItIs() {
        final String html = english(() -> WrittenFileNotice.html("export.done", Path.of("/R&D/a<b>.csv")));

        assertTrue(html, html.contains("R&amp;D"));
        assertTrue(html, html.contains("a&lt;b&gt;.csv"));
    }

    // A dialog closed while the chart was written has no place for the balloon
    public void testWithoutTheDialogTheNoticeGoesOverTheToolWindow() {
        final ShownBalloons balloons = ShownBalloons.of(getProject(), getTestRootDisposable());

        english(() -> WrittenFileNotice.showOver(new JPanel(), getProject(), "Metrics", "charts.export.done",
                Path.of("/reports/cc.svg")));

        assertEquals(List.of("Metrics"), balloons.toolWindows());
        assertTrue(balloons.texts().get(0), balloons.texts().get(0).startsWith("Chart exported to "));
    }

    public void testTheLinkOfAPictureOpensItInTheEditor() throws IOException {
        final File picture = FileUtil.createTempFile("chart", ".svg", true);
        FileUtil.writeToFile(picture, "<svg xmlns=\"http://www.w3.org/2000/svg\"/>");
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(picture);
        try {
            WrittenFileNotice.opener(getProject(), picture.toPath())
                    .hyperlinkUpdate(new HyperlinkEvent(this, HyperlinkEvent.EventType.ACTIVATED, null, "open"));

            assertTrue(FileEditorManager.getInstance(getProject()).isFileOpen(file));
        } finally {
            FileEditorManager.getInstance(getProject()).closeFile(file);
        }
    }
}
