package stau.metro.ui;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.HyperlinkAdapter;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.MetroBundle;

import javax.swing.JComponent;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import java.awt.Point;
import java.nio.file.Path;
import java.util.Locale;

/// The balloon that ends an export: what was written and where, with a link that opens the file or, when it is not one
/// to look at in the IDE, shows it in the file manager.
public final class WrittenFileNotice {

    private static final int MAX_PATH_LENGTH = 90;
    // Time to read the path and to follow the link
    private static final int FADEOUT_MS = 10_000;

    private WrittenFileNotice() {
    }

    /// What the link does with a file.
    enum Opening {
        BROWSER, EDITOR, FILE_MANAGER;

        static @NotNull Opening of(@NotNull Path file) {
            final String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
            if (name.endsWith(".html")) {
                return BROWSER;
            }
            if (name.endsWith(".png") || name.endsWith(".svg")) {
                return EDITOR;
            }
            return RevealFileAction.isSupported() ? FILE_MANAGER : EDITOR;
        }

        private @Nls String linkText() {
            return switch (this) {
                case BROWSER -> MetroBundle.message("ui.file.open.browser");
                case EDITOR -> MetroBundle.message("ui.file.open");
                case FILE_MANAGER -> MetroBundle.message("ui.file.reveal", RevealFileAction.getFileManagerName());
            };
        }
    }

    /// @param key the message that says what was written, whose parameter is where
    /// @return the text of the balloon, as HTML, where the path is escaped: its names come from the user
    public static @NotNull @Nls String html(@NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key,
                                            @NotNull Path file) {
        final String path = StringUtil.shortenPathWithEllipsis(
                FileUtil.getLocationRelativeToUserHome(file.toString()), MAX_PATH_LENGTH);
        return MetroBundle.message(key, StringUtil.escapeXmlEntities(path)) + " <a href=\"open\">"
                + StringUtil.escapeXmlEntities(Opening.of(file).linkText()) + "</a>";
    }

    /// @return what follows the link of [#html]
    public static @NotNull HyperlinkListener opener(@NotNull Project project, @NotNull Path file) {
        return new HyperlinkAdapter() {
            @Override
            protected void hyperlinkActivated(@NotNull HyperlinkEvent event) {
                open(project, file);
            }
        };
    }

    /// Shows the balloon over a tool window of the project, or over its button when it is hidden.
    public static void show(@NotNull Project project, @NonNls @NotNull String toolWindowId,
                            @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key,
                            @NotNull Path file) {
        ToolWindowManager.getInstance(project).notifyByBalloon(toolWindowId, MessageType.INFO, html(key, file), null,
                opener(project, file));
    }

    /// Shows the balloon over the content of a dialog that is not modal, which may cover the tool window; over the tool
    /// window once the dialog is closed.
    public static void showOver(@NotNull JComponent content, @NotNull Project project,
                                @NonNls @NotNull String toolWindowId,
                                @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key,
                                @NotNull Path file) {
        if (!content.isShowing()) {
            show(project, toolWindowId, key, file);
            return;
        }
        JBPopupFactory.getInstance()
                .createHtmlTextBalloonBuilder(html(key, file), MessageType.INFO, opener(project, file))
                .setFadeoutTime(FADEOUT_MS)
                .createBalloon()
                .show(new RelativePoint(content, new Point(content.getWidth() / 2, content.getHeight())),
                        Balloon.Position.above);
    }

    private static void open(@NotNull Project project, @NotNull Path file) {
        switch (Opening.of(file)) {
            case BROWSER -> BrowserUtil.browse(file);
            case FILE_MANAGER -> RevealFileAction.openFile(file);
            case EDITOR -> {
                // The export told the VFS about it (ExportedFiles)
                final VirtualFile known = LocalFileSystem.getInstance().findFileByNioFile(file);
                final VirtualFile found = known != null ? known
                        : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file);
                if (found != null && !project.isDisposed()) {
                    new OpenFileDescriptor(project, found).navigate(true);
                }
            }
        }
    }
}
