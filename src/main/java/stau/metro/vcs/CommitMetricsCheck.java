package stau.metro.vcs;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.CoroutinesKt;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangesUtil;
import com.intellij.openapi.vcs.changes.ui.BooleanCommitOption;
import com.intellij.openapi.vcs.checkin.CheckinHandler;
import com.intellij.openapi.vcs.checkin.CommitCheck;
import com.intellij.openapi.vcs.checkin.CommitInfo;
import com.intellij.openapi.vcs.checkin.CommitProblem;
import com.intellij.openapi.vcs.checkin.CommitProblemWithDetails;
import com.intellij.openapi.vcs.ui.RefreshableOnComponent;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.platform.util.progress.StepsKt;
import com.intellij.util.concurrency.AppExecutorUtil;
import kotlin.coroutines.Continuation;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.Dispatchers;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.ChangedText;
import stau.metro.changes.ChangesCheck;
import stau.metro.changes.ChangesReport;
import stau.metro.changes.MergeState;
import stau.metro.changes.UnreadableChangeException;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.file.ChangesTexts;
import stau.metro.ui.file.MyChangesTab;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/// Tells before a commit that the code it changes gets worse ([ChangesCheck]): "2 methods got worse", with a link to see
/// them in the tab My Changes, which also shows what is not worth telling here, that a class that was already beyond a
/// threshold grows ([ChangesReport#isWorthTellingBeforeCommit]). The commit can always go on. It is off until the user
/// asks for it, in the options of the commit or in that tab.
///
/// It runs in the background and only for so long: a commit does not wait for a measure ([#LIMIT]). It is not
/// dumb-aware, so while the IDE indexes the platform leaves it out and says so. What a commit takes is compared with the
/// last commit also when it amends it. A merge is not checked: what it brings is not the work of who commits it.
final class CommitMetricsCheck extends CheckinHandler implements CommitCheck {

    /// How long a commit waits for the check.
    static final Duration LIMIT = Duration.ofSeconds(10);

    private static final Logger LOG = Logger.getInstance(CommitMetricsCheck.class);
    private static final @NonNls String TOOL_WINDOW_ID = "StauMetro";
    // How often the check looks whether its time is over or the commit was cancelled
    private static final int LOOK_AGAIN_MS = 100;

    private final Project project;

    CommitMetricsCheck(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public @NotNull RefreshableOnComponent getBeforeCheckinConfigurationPanel() {
        return BooleanCommitOption.create(project, this, false, MetroBundle.message("commit.option"),
                () -> StauMetroConfig.getInstance().isCheckBeforeCommit(),
                enabled -> StauMetroConfig.getInstance().setCheckBeforeCommit(enabled));
    }

    // It changes nothing, but it has to see the code as those that format it leave it: it is the last of them, by the
    // order of its factory. Of the later ones, the platform shows some in a modal dialog and runs others once the commit
    // is done.
    @Override
    public @NotNull ExecutionOrder getExecutionOrder() {
        return ExecutionOrder.MODIFICATION;
    }

    @Override
    public boolean isEnabled() {
        return StauMetroConfig.getInstance().isCheckBeforeCommit();
    }

    // Each call is the last thing that the one around it does, so none has to be resumed here
    @Override
    public @Nullable Object runCheck(@NotNull CommitInfo commit, @NotNull Continuation<? super CommitProblem> result) {
        final List<Change> changes = commit.isVcsCommit() ? List.copyOf(commit.getCommittedChanges()) : List.of();
        if (changes.isEmpty() || MergeState.of(project, pathsOf(changes))) {
            return null;
        }
        return BuildersKt.withContext(Dispatchers.getDefault(),
                (scope, inContext) -> StepsKt.withProgressText(MetroBundle.message("commit.progress"),
                        (sameScope, withText) -> CoroutinesKt.<CommitProblem>coroutineToIndicator(
                                progress -> check(changes, progress, LIMIT), withText), inContext), result);
    }

    private static Set<@NonNls String> pathsOf(List<Change> changes) {
        return changes.stream().map(ChangesUtil::getFilePath).map(FilePath::getPath).collect(Collectors.toSet());
    }

    /// Checks what a commit takes. In a background thread, outside a read action.
    ///
    /// @param commit the progress of the commit, which cancels the check
    /// @return `null` if there is nothing worse to tell, or if the check could not finish, which it says
    @Nullable CommitProblem check(@NotNull List<Change> changes, @NotNull ProgressIndicator commit,
                                  @NotNull Duration limit) {
        final EmptyProgressIndicator progress = new EmptyProgressIndicator();
        final long end = System.nanoTime() + limit.toNanos();
        final Runnable look = () -> {
            if (commit.isCanceled() || System.nanoTime() >= end) {
                progress.cancel();
            }
        };
        final ScheduledFuture<?> watch = AppExecutorUtil.getAppScheduledExecutorService()
                .scheduleWithFixedDelay(look, LOOK_AGAIN_MS, LOOK_AGAIN_MS, TimeUnit.MILLISECONDS);
        try {
            final CommitProblem problem = ProgressManager.getInstance().runProcess(() -> {
                // here and not only in the other thread, which a short check does not wait for
                look.run();
                progress.checkCanceled();
                return compare(changes);
            }, progress);
            commit.checkCanceled();
            return problem;
        } catch (ProcessCanceledException e) {
            commit.checkCanceled();
            if (project.isDisposed()) {
                throw e;
            }
            tell(MetroBundle.message("commit.no-time", String.valueOf(limit.toSeconds())));
        } catch (UnreadableChangeException e) {
            LOG.info(e);
            tell(MetroBundle.message("commit.unreadable", e.getFile()));
        } finally {
            watch.cancel(false);
        }
        return null;
    }

    private @Nullable CommitProblem compare(List<Change> changes) {
        final List<ChangedText> texts = new ArrayList<>();
        for (final Change change : changes) {
            ProgressManager.checkCanceled();
            final ChangedText text = ChangedTexts.inCommit(project, change);
            if (text != null) {
                texts.add(text);
            }
        }
        final ChangesReport report = ChangesCheck.of(project, texts);
        if (report.isWorthTellingBeforeCommit()) {
            return new Worse(texts, report);
        }
        if (!report.failed().isEmpty()) {
            tell(MetroBundle.message("commit.failed", ChangesTexts.namesOf(report.failed())));
        }
        return null;
    }

    private void tell(@Nls String message) {
        ApplicationManager.getApplication().invokeLater(
                () -> ToolWindowManager.getInstance(project).notifyByBalloon(TOOL_WINDOW_ID, MessageType.INFO, message),
                project.getDisposed());
    }

    /// What got worse, as the commit says it.
    private record Worse(@NotNull List<ChangedText> texts, @NotNull ChangesReport report)
            implements CommitProblemWithDetails {

        @Override
        public @NotNull String getText() {
            return ChangesTexts.inShort(report);
        }

        @Override
        public @NotNull String getShowDetailsLink() {
            return MetroBundle.message("commit.review");
        }

        @Override
        public @NotNull String getShowDetailsAction() {
            return MetroBundle.message("commit.review");
        }

        @Override
        public void showDetails(@NotNull Project project) {
            MyChangesTab.show(project, texts, report);
        }
    }
}
