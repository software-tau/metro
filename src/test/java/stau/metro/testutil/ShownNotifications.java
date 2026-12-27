package stau.metro.testutil;

import com.intellij.notification.Notification;
import com.intellij.notification.Notifications;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.Project;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/// The notifications of the plugin that a project shows, with the actions as a user presses them.
public final class ShownNotifications {

    private static final int WAIT_SECONDS = 20;

    private final List<Notification> shown = new CopyOnWriteArrayList<>();

    private ShownNotifications() {
    }

    /// Keeps the notifications from now on, until the parent is disposed.
    public static @NotNull ShownNotifications of(@NotNull Project project, @NotNull Disposable parent) {
        final ShownNotifications notifications = new ShownNotifications();
        project.getMessageBus().connect(parent).subscribe(Notifications.TOPIC, new Notifications() {
            @Override
            public void notify(@NotNull Notification notification) {
                if ("Stau Metro".equals(notification.getGroupId())) {
                    notifications.shown.add(notification);
                }
            }
        });
        return notifications;
    }

    /// Waits for the next notification, which this takes out, so that the one after it is the next one.
    public @NotNull Notification next() {
        PlatformTestUtil.waitWithEventsDispatching("No notification", () -> !shown.isEmpty(), WAIT_SECONDS);
        return shown.removeFirst();
    }

    /// Those shown and not taken yet.
    public @NotNull List<Notification> pending() {
        return List.copyOf(shown);
    }

    /// The title and the text, one under the other, as the user reads them.
    public static @NotNull String textOf(@NotNull Notification notification) {
        return Tooltips.shown(notification.getTitle()) + "\n" + Tooltips.shown(notification.getContent());
    }

    /// The texts of the actions, in their order.
    public static @NotNull List<String> actionsOf(@NotNull Notification notification) {
        return notification.getActions().stream().map(AnAction::getTemplateText).toList();
    }

    /// Presses the action with that text.
    public static void press(@NotNull Notification notification, @NotNull String text) {
        final AnAction action = notification.getActions().stream()
                .filter(each -> text.equals(each.getTemplateText())).findFirst()
                .orElseThrow(() -> new AssertionError(text + " is not among " + actionsOf(notification)));
        Notification.fire(notification, action, null);
    }
}
