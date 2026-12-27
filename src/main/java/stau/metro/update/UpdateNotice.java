package stau.metro.update;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.editor.HintSettings;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.PluginVersion;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.MetroNotifications;
import stau.metro.ui.UserHelp;

import java.util.ArrayList;
import java.util.List;

/// The notification of an update of the plugin: the new version, what is new that nobody would find by chance, and what a
/// user would take for an error: that the values of the metrics change and that the hints of the editor are fewer than
/// before, each only if it is so, with what to do. It links to the release notes. In a project whose baseline accepts
/// values that an earlier version may have measured in another way, it also offers to measure the project, which is how to
/// update the baseline.
final class UpdateNotice {

    /// The action that measures the whole project; the notice has no button for it where it is not registered.
    static final @NonNls String MEASURE_PROJECT_ACTION = "StauMetro.MeasureProject";

    private UpdateNotice() {
    }

    /// Shows the notification if the plugin was updated and no project told it yet. Reads the baseline of the project,
    /// so not in the EDT.
    static void showIfUpdated(@NotNull Project project) {
        final PluginUpdate update = PluginUpdate.claim(StauMetroConfig.getInstance(), PluginVersion.get());
        if (update != null) {
            create(update, ProjectBaseline.acceptancesOf(project)).notify(project);
        }
    }

    static @NotNull Notification create(@NotNull PluginUpdate update, @NotNull Acceptances acceptances) {
        final boolean staleBaseline = update.changesValues() && isStale(acceptances, update.to());
        final boolean fewerHints = update.hadHintsEverywhere() && HintSettings.leaveOutWhatIsFar();
        final Notification notification = MetroNotifications.create(NotificationType.INFORMATION,
                MetroBundle.message("update.title", update.to()), textOf(update, staleBaseline, fewerHints));
        notification.addAction(MetroNotifications.helpAction("update.whats-new.action", UserHelp.RELEASE_NOTES));
        final NotificationAction measure = staleBaseline ? MetroNotifications.action(MEASURE_PROJECT_ACTION) : null;
        if (measure != null) {
            notification.addAction(measure);
        }
        if (fewerHints) {
            notification.addAction(NotificationAction.create(MetroBundle.message("update.hints.action"),
                    (event, shown) -> {
                        final Project project = event.getProject();
                        if (project != null) {
                            HintSettings.show(project);
                        }
                    }));
        }
        return notification;
    }

    private static @Nls String textOf(PluginUpdate update, boolean staleBaseline, boolean fewerHints) {
        // The balloon only shows two lines until it is opened: first what has to be done, or else what is new
        final List<String> texts = new ArrayList<>();
        if (staleBaseline) {
            texts.add(MetroBundle.message("update.values.baseline", MetroBundle.message("baseline.group.action"),
                    MetroBundle.message("baseline.update.action")));
        }
        if (update.bringsMapAndExplanations()) {
            texts.add(MetroBundle.message("update.features", MetroBundle.message("map.tab"),
                    MetroBundle.message("action.StauMetro.CheckMyChanges.text")));
        }
        if (!staleBaseline && update.changesValues()) {
            texts.add(MetroBundle.message("update.values"));
        }
        if (fewerHints) {
            texts.add(MetroBundle.message("update.hints",
                    StringUtil.escapeXmlEntities(HintSettings.nameOfLeavingOut())));
        }
        return String.join("<br>", texts);
    }

    // Whether the project accepts values that this version may measure in another way. A baseline that does not say its
    // version is of one that did not write it
    private static boolean isStale(Acceptances acceptances, String current) {
        final String version = acceptances.getPluginVersion();
        return !acceptances.isEmpty()
                && ValueChanges.between(version == null ? PluginUpdate.LAST_UNRECORDED : version, current);
    }
}
