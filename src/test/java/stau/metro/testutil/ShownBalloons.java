package stau.metro.testutil;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindowBalloonShowOptions;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.toolWindow.ToolWindowHeadlessManagerImpl;
import org.jetbrains.annotations.NotNull;

import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/// The balloons a project shows over its tool windows, which the manager of the tests drops.
public final class ShownBalloons {

    private final List<ToolWindowBalloonShowOptions> shown = new CopyOnWriteArrayList<>();

    private ShownBalloons() {
    }

    /// Keeps the balloons from now on, until the parent is disposed; the project has no tool window meanwhile.
    public static @NotNull ShownBalloons of(@NotNull Project project, @NotNull Disposable parent) {
        final ShownBalloons balloons = new ShownBalloons();
        ServiceContainerUtil.replaceService(project, ToolWindowManager.class,
                new ToolWindowHeadlessManagerImpl(project) {
                    @Override
                    public void notifyByBalloon(@NotNull ToolWindowBalloonShowOptions options) {
                        balloons.shown.add(options);
                    }
                }, parent);
        return balloons;
    }

    /// The HTML of each balloon, in their order.
    public @NotNull List<String> texts() {
        return shown.stream().map(ToolWindowBalloonShowOptions::getHtmlBody).toList();
    }

    /// Follows a link of the last balloon.
    ///
    /// @param target the target of the link, as its `href` has it
    public void follow(@NotNull String target) {
        final HyperlinkListener listener = shown.getLast().getListener();
        if (listener == null || !shown.getLast().getHtmlBody().contains("href=\"" + target + "\"")) {
            throw new AssertionError("No link " + target + " in " + shown.getLast().getHtmlBody());
        }
        listener.hyperlinkUpdate(new HyperlinkEvent(this, HyperlinkEvent.EventType.ACTIVATED, null, target));
    }

    /// The tool window that each balloon is over, in their order.
    public @NotNull List<String> toolWindows() {
        return shown.stream().map(ToolWindowBalloonShowOptions::getToolWindowId).toList();
    }
}
