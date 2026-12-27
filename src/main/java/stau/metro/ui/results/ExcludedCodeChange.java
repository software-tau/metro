package stau.metro.ui.results;

import com.intellij.ide.DataManager;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.SharedFilesCheck;
import stau.metro.sharing.SharedFilesCheck.Ignored;
import stau.metro.ui.MetroNotifications;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/// Adds paths to the list of code that the project excludes from the metrics ([ExcludedCode]), or takes them away, and
/// says so in one notification, whose Undo stays in the tool window of the notifications. It also says what is left to
/// do with the list: to commit it or, when Git ignores it, to change that, since then nobody else gets it. That the
/// results shown are of before the change is not in it: they have a notice of their own, with Recalculate
/// ([ExcludedCodeNotice]). In the EDT.
public final class ExcludedCodeChange {

    // The paths a notification names; the rest are counted
    private static final int MAX_NAMED = 3;
    private static final @NonNls String FILE = ProjectRunSettings.FILE_NAME;

    private ExcludedCodeChange() {
    }

    /// Excludes files and directories from the metrics.
    ///
    /// @param paths their entries of the list ([ExcludedCode#entryFor])
    public static void exclude(@NotNull Project project, @NotNull Collection<String> paths) {
        change(project, paths, true);
    }

    /// Says that what was to be excluded has no path that the list can have, such as a package in the project directory
    /// itself.
    static void tellNothingToExclude(@NotNull Project project) {
        tell(project, MessageType.INFO, MetroBundle.message("excluded.none"));
    }

    /// Takes files and directories out of the list, so that they are measured again. Those that another pattern covers
    /// stay excluded.
    ///
    /// @param paths their entries of the list ([ExcludedCode#entryFor])
    public static void include(@NotNull Project project, @NotNull Collection<String> paths) {
        change(project, paths, false);
    }

    private static void change(Project project, Collection<String> paths, boolean exclude) {
        if (paths.isEmpty() || !ProjectRunSettings.isAvailable(project)) {
            return;
        }
        final ProjectRunSettings settings = ProjectRunSettings.getInstance(project);
        if (!settings.getFile().checkReadable()) {
            tell(project, MessageType.WARNING, MetroBundle.message("excluded.damaged",
                    StringUtil.escapeXmlEntities(Objects.toString(settings.getFile().problem(), ""))));
            return;
        }
        if (settings.isReadOnly()) {
            tell(project, MessageType.WARNING, MetroBundle.message("excluded.read-only", fileOf(project)));
            return;
        }
        final ExcludedCode before = settings.getExcluded();
        final ExcludedCode after = exclude ? before.with(paths) : before.without(paths);
        settings.setExcluded(after);
        SharedFilesCheck.getInstance(project).check(List.of(FILE), ModalityState.nonModal(), ignored -> {
            final Notification notification = exclude ? excluded(project, named(paths), ignored)
                    : included(project, named(paths), ignored);
            notification.addAction(NotificationAction.createSimpleExpiring(MetroBundle.message("excluded.undo"),
                    () -> undo(project, before, after)));
            notification.notify(project);
        });
    }

    // The balloon only shows two lines until it is opened. What was excluded comes first, except when Git ignores the
    // list, as then there is something to do. Why it does is told once in each project, and how to change it every time
    private static Notification excluded(Project project, @Nls String paths, List<Ignored> ignored) {
        if (ignored.isEmpty()) {
            return MetroNotifications.create(NotificationType.INFORMATION, MetroBundle.message("excluded.done.title"),
                    paths + "<br>" + MetroBundle.message("excluded.done.share", fileOf(project)));
        }
        final SharedFilesCheck shared = SharedFilesCheck.getInstance(project);
        final Notification notification = shared.wasTold(FILE)
                ? MetroNotifications.create(NotificationType.INFORMATION, MetroBundle.message("excluded.done.title"),
                        MetroBundle.message("excluded.done.ignored.again", fileOf(project)) + "<br>" + paths)
                : MetroNotifications.create(NotificationType.WARNING,
                        MetroBundle.message("excluded.done.ignored.title"),
                        MetroBundle.message("excluded.done.ignored", fileOf(project)) + " "
                                + shared.explain(ignored.getFirst()) + "<br>" + paths);
        shared.markTold(List.of(FILE));
        notification.addAction(shared.actionFor(ignored, notification));
        return notification;
    }

    // With a list that Git ignores there is nothing to do: the others measure that code already
    private static Notification included(Project project, @Nls String paths, List<Ignored> ignored) {
        return MetroNotifications.create(NotificationType.INFORMATION, MetroBundle.message("excluded.included.title"),
                ignored.isEmpty() ? paths + "<br>" + MetroBundle.message("excluded.included.share", fileOf(project))
                        : paths);
    }

    /// Gives back what a change did to the list, and keeps what changed in it since.
    static void undo(@NotNull Project project, @NotNull ExcludedCode before, @NotNull ExcludedCode after) {
        if (!ProjectRunSettings.isAvailable(project)) {
            return;
        }
        final ProjectRunSettings settings = ProjectRunSettings.getInstance(project);
        final List<String> now = new ArrayList<>(settings.getExcluded().patterns());
        final List<String> added = new ArrayList<>(after.patterns());
        added.removeAll(before.patterns());
        now.removeAll(added);
        final List<String> removed = new ArrayList<>(before.patterns());
        removed.removeAll(after.patterns());
        now.addAll(removed);
        settings.setExcluded(ExcludedCode.of(now));
    }

    /// Calculates the metrics of the view again, as its toolbar does, or says why it cannot.
    static void recalculate(@NotNull MetricsView view) {
        final AnAction action = view.updateAction();
        final AnActionEvent event = AnActionEvent.createEvent(action,
                DataManager.getInstance().getDataContext(view.getMetricsDisplay().getComponent()), null,
                MetricsView.TOOL_WINDOW_ID, ActionUiKind.NONE, null);
        ActionUtil.updateAction(action, event);
        if (event.getPresentation().isEnabled()) {
            ActionUtil.performAction(action, event);
        } else {
            tell(view.getProject(), MessageType.INFO,
                    StringUtil.escapeXmlEntities(event.getPresentation().getDescription()));
        }
    }

    // The file of the list as the messages name it, in HTML
    private static @NonNls String fileOf(Project project) {
        return StringUtil.escapeXmlEntities(SharedFiles.pathOf(project, FILE));
    }

    // In HTML too
    private static @Nls String named(Collection<String> paths) {
        final List<String> all = List.copyOf(paths);
        final String first = String.join(", ", all.subList(0, Math.min(all.size(), MAX_NAMED)));
        return StringUtil.escapeXmlEntities(all.size() <= MAX_NAMED ? first
                : first + MetroBundle.message("snapshot.reading.and-more", all.size() - MAX_NAMED));
    }

    // Why nothing was done, over the tool window
    private static void tell(Project project, MessageType type, @Nls String html) {
        ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, type, html, null, null);
    }
}
