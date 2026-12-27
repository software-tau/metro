package stau.metro.ui.results;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.SharedFilesCheck;
import stau.metro.ui.LiteralText;
import stau.metro.ui.MetroNotifications;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Creates the project baseline from a run, or brings it up to date: every value beyond a threshold of the profile is
/// accepted ([Acceptances#withBaselineOf]). Those of a run of a module or a directory are accepted under the keys of
/// the whole project, looked for under a progress that can be cancelled ([AcceptanceActions#withProjectKeys]).
///
/// It asks first only when some values got worse since they were accepted, as they are what the baseline is there to show
/// and accepting them again hides them, or when some are of files with changes that are not committed
/// ([UncommittedFiles]): a single question for both. Any other time the notification that says what changed is enough, as
/// its Undo gives back the acceptances there were ([ProjectBaseline#undo]). It also says when Git ignores the file,
/// which then reaches nobody else, and after the first baseline it offers to set up continuous integration, which is
/// what makes the most of one.
public final class BaselineFromRun {

    /// The registered action that sets up continuous integration.
    static final @NonNls String SET_UP_CI_ACTION = "StauMetro.SetUpCi";

    private final Project project;
    private final boolean offerCi;

    private BaselineFromRun(@NotNull Project project, boolean offerCi) {
        this.project = project;
        this.offerCi = offerCi;
    }

    /// Accepts the values and says what changed. From the EDT.
    ///
    /// @param offerCi whether the first baseline of the project offers to set up continuous integration
    public static void create(@NotNull Project project, @NotNull MetricsRun run, @NotNull MetricsProfile profile,
                              boolean offerCi) {
        // a run of a module or a directory does not know the elements of the same name out of it
        AcceptanceActions.withProjectKeys(project, run,
                run.hasKeysOfProject() ? Map.of() : Acceptances.beyondThresholds(run, profile),
                projectKeys -> new BaselineFromRun(project, offerCi).create(run, profile, projectKeys));
    }

    private void create(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                        @NotNull Map<MetricLevel, Map<String, String>> projectKeys) {
        final ProjectBaseline baseline = ProjectBaseline.getInstance(project);
        // it says itself that its file cannot be read, and nothing would be written
        if (!baseline.getFile().checkReadable()) {
            return;
        }
        Acceptances before = baseline.getAcceptances();
        Acceptances.Baseline created = before.withBaselineOf(run, profile, projectKeys);
        final int uncommitted = UncommittedFiles.count(project, run, profile, projectKeys, before,
                created.acceptances());
        if (uncommitted == UncommittedFiles.CANCELLED) {
            return;
        }
        if (created.worsened() > 0 || uncommitted > 0) {
            if (!confirms(created, before.isEmpty(), uncommitted)) {
                return;
            }
            // the file may have changed on disk while the question was open
            before = baseline.getAcceptances();
            created = before.withBaselineOf(run, profile, projectKeys);
        }
        // the views of the project follow the change (BaselineListener)
        baseline.replace(created.acceptances());
        show(noticeOf(SharedFiles.pathOf(project, ProjectBaseline.FILE_NAME), before, created),
                before, created.acceptances());
    }

    // The button says what it does in spite of the changes, when there are some
    private boolean confirms(@NotNull Acceptances.Baseline created, boolean first, int uncommitted) {
        final List<String> lines = new ArrayList<>(3);
        lines.add(MetroBundle.message(first ? "baseline.create.confirm" : "baseline.update.confirm",
                NumberTexts.formatCount(created.accepted())));
        if (created.worsened() > 0) {
            lines.add(MetroBundle.message("baseline.update.confirm.worse",
                    NumberTexts.formatCount(created.worsened())));
        }
        if (uncommitted > 0) {
            lines.add(MetroBundle.message("baseline.confirm.uncommitted", NumberTexts.formatCount(uncommitted),
                    uncommitted));
        }
        final String title = MetroBundle.message(first ? "baseline.create.ok" : "baseline.update.ok");
        final String accept = uncommitted == 0 ? title
                : MetroBundle.message(first ? "baseline.create.anyway" : "baseline.update.anyway");
        return Messages.showOkCancelDialog(project, LiteralText.html(lines), title, accept, Messages.getCancelButton(),
                Messages.getQuestionIcon()) == Messages.OK;
    }

    /// What the notification says.
    ///
    /// @param ignored the title when Git ignores the file
    /// @param text    HTML, first what matters most: the notification folds what does not fit in two lines
    /// @param detail  HTML too, what goes after the rest, or empty
    /// @param written whether the file has a baseline that was not in it before, to be shared
    /// @param first   whether the project had no baseline before
    record Notice(@NotNull @Nls String title, @NotNull @Nls String ignored, @NotNull @Nls String text,
                  @NotNull @Nls String detail, boolean written, boolean first) {

        // There is nothing in the file to share
        static Notice notWritten(@NotNull @Nls String title, @NotNull @Nls String text) {
            return new Notice(title, title, text, "", false, false);
        }
    }

    // The file is worth a look at whether Git ignores it only when there is something new in it to share
    private void show(Notice notice, Acceptances before, Acceptances after) {
        if (!notice.written()) {
            final Notification notification = MetroNotifications.create(NotificationType.INFORMATION, notice.title(),
                    notice.text());
            if (!after.equals(before)) {
                notification.addAction(undo(before, after));
            }
            notification.notify(project);
            return;
        }
        final SharedFilesCheck shared = SharedFilesCheck.getInstance(project);
        shared.check(List.of(ProjectBaseline.FILE_NAME), ModalityState.nonModal(), ignored -> {
            final String detail = notice.detail().isEmpty() ? "" : "<br>" + notice.detail();
            final Notification notification;
            if (ignored.isEmpty()) {
                notification = MetroNotifications.create(NotificationType.INFORMATION, notice.title(),
                        notice.text() + " " + MetroBundle.message("baseline.share") + detail);
            } else {
                notification = MetroNotifications.create(NotificationType.WARNING, notice.ignored(),
                        shared.explain(ignored.getFirst()) + "<br>" + notice.text() + detail);
                notification.addAction(shared.actionFor(ignored, notification));
            }
            notification.addAction(undo(before, after));
            final NotificationAction setUpCi = offerCi && notice.first()
                    ? MetroNotifications.action(SET_UP_CI_ACTION) : null;
            if (setUpCi != null) {
                notification.addAction(setUpCi);
            }
            notification.notify(project);
        });
    }

    private NotificationAction undo(Acceptances before, Acceptances after) {
        return NotificationAction.createSimpleExpiring(MetroBundle.message("baseline.undo.action"), () -> {
            if (ProjectBaseline.isAvailable(project)) {
                ProjectBaseline.getInstance(project).undo(before, after);
            }
        });
    }

    /// What happened to the acceptances: a baseline created, brought up to date or left without acceptances, or that
    /// nothing changed.
    ///
    /// @param path the file of the acceptances, as [SharedFiles#pathOf] names it
    static @NotNull Notice noticeOf(@NotNull String path, @NotNull Acceptances before,
                                    @NotNull Acceptances.Baseline created) {
        final String file = StringUtil.escapeXmlEntities(path);
        // The formatted number is shown; the plain one chooses the singular or the plural
        final int accepted = created.accepted();
        final String count = NumberTexts.formatCount(accepted);
        final Acceptances after = created.acceptances();
        if (after.equals(before)) {
            return accepted == 0 ? Notice.notWritten(MetroBundle.message("baseline.create.nothing.title"),
                    MetroBundle.message("baseline.create.nothing"))
                    : Notice.notWritten(MetroBundle.message("baseline.update.unchanged.title"),
                            MetroBundle.message("baseline.update.unchanged", count, file));
        }
        if (after.isEmpty()) {
            return Notice.notWritten(MetroBundle.message("baseline.updated.title"),
                    MetroBundle.message("baseline.update.emptied", file));
        }
        final String text = MetroBundle.message("baseline.created", count, file, accepted);
        return before.isEmpty() ? new Notice(MetroBundle.message("baseline.created.title"),
                MetroBundle.message("baseline.created.ignored.title"), text, "", true, true)
                : new Notice(MetroBundle.message("baseline.updated.title"),
                        MetroBundle.message("baseline.updated.ignored.title"), text,
                        MetroBundle.message("baseline.updated.detail", NumberTexts.formatCount(created.changed()),
                                NumberTexts.formatCount(created.removed())), true, false);
    }
}
