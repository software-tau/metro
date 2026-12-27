package stau.metro.ui;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.help.HelpManager;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.MetroBundle;

/// The notifications of the plugin, all of the group `Stau Metro` that `plugin.xml` registers, so that one row of
/// **Settings | Appearance & Behavior | Notifications** decides how they show.
public final class MetroNotifications {

    /// The id of the group, which the settings show as its name.
    static final @NonNls String GROUP = "Stau Metro";

    private MetroNotifications() {
    }

    /// A notification to add actions to and show with [Notification#notify].
    ///
    /// @param title plain text
    /// @param text  HTML
    public static @NotNull Notification create(@NotNull NotificationType type, @NotNull @Nls String title,
                                               @NotNull @Nls String text) {
        return new Notification(GROUP, StringUtil.escapeXmlEntities(title), text, type);
    }

    /// An action that runs a registered one, with its text, and takes the balloon away; the notification stays in the
    /// tool window of the notifications.
    ///
    /// @return `null` if no action has that id
    public static @Nullable NotificationAction action(@NotNull @NonNls String id) {
        final AnAction action = ActionManager.getInstance().getAction(id);
        final String text = action == null ? null : action.getTemplateText();
        return text == null ? null : NotificationAction.create(text, (event, notification) -> {
            notification.hideBalloon();
            ActionUtil.performAction(action, event);
        });
    }

    /// An action that opens a page of the user help and leaves the notification as it is.
    ///
    /// @param key   the text of the action
    /// @param topic one of the constants of [UserHelp]
    public static @NotNull NotificationAction helpAction(
            @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key, @NotNull @NonNls String topic) {
        return NotificationAction.createSimple(MetroBundle.messagePointer(key),
                () -> HelpManager.getInstance().invokeHelp(topic));
    }
}
