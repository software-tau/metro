package stau.metro.ai;

import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.datatransfer.StringSelection;
import java.util.function.Supplier;

/// Copy as AI Prompt: writes the prompt of an element ([AssistantPrompt]) to the clipboard and says so in a balloon.
/// The plugin sends nothing to anybody: the user pastes the text where they want.
public final class PromptCopy {

    private static final int FADEOUT_MS = 5_000;

    private PromptCopy() {
    }

    /// The place of the balloon for the selected row of a table or a list: under it, in the middle of what is seen of
    /// it, so that the row stays in sight. In the EDT.
    ///
    /// @return `null` if the rows are not on the screen
    public static @Nullable RelativePoint under(@NotNull JComponent rows) {
        if (!rows.isShowing()) {
            return null;
        }
        final Point corner = JBPopupFactory.getInstance().guessBestPopupLocation(rows).getPoint(rows);
        final Rectangle seen = rows.getVisibleRect();
        return new RelativePoint(rows, new Point(seen.x + seen.width / 2, corner.y));
    }

    /// Copies the prompt; to be called in the EDT. The code is read in the background, as the Kotlin Analysis API
    /// refuses the EDT.
    ///
    /// @param read  gives the subject, in a read action; `null` if there is nothing to ask for any more
    /// @param where the place that the balloon goes under, asked for when it is shown; the bottom of the window without
    ///              one
    public static void start(@NotNull Project project, @NotNull Supplier<@Nullable PromptSubject> read,
                             @NotNull Supplier<@Nullable RelativePoint> where) {
        ReadAction.nonBlocking(() -> read(read))
                // it expires with the project too
                .withDocumentsCommitted(project)
                .coalesceBy(PromptCopy.class, project)
                .finishOnUiThread(ModalityState.defaultModalityState(), prompt -> finish(project, prompt, where))
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    private static @Nullable String read(Supplier<@Nullable PromptSubject> read) {
        try {
            final PromptSubject subject = read.get();
            return subject == null ? null : AssistantPrompt.of(subject, AssistantTools.areLoaded());
        } catch (IndexNotReadyException e) {
            return null;
        }
    }

    private static void finish(Project project, @Nullable String prompt, Supplier<@Nullable RelativePoint> where) {
        if (prompt != null) {
            CopyPasteManager.getInstance().setContents(new StringSelection(prompt));
            show(project, MetroBundle.message("ai.copied"), MessageType.INFO, where);
        } else {
            show(project, MetroBundle.message(DumbService.isDumb(project) ? "ai.not.copied.indexing" : "ai.not.copied"),
                    MessageType.WARNING, where);
        }
    }

    private static void show(Project project, @Nls String text, MessageType type,
                             Supplier<@Nullable RelativePoint> where) {
        final RelativePoint given = where.get();
        final RelativePoint point = given == null ? bottomOf(project) : given;
        if (point != null) {
            JBPopupFactory.getInstance().createHtmlTextBalloonBuilder(text, type, null).setFadeoutTime(FADEOUT_MS)
                    .createBalloon().show(point, given == null ? Balloon.Position.above : Balloon.Position.below);
        }
    }

    private static @Nullable RelativePoint bottomOf(Project project) {
        final JFrame frame = WindowManager.getInstance().getFrame(project);
        return frame == null ? null : RelativePoint.getSouthOf(frame.getRootPane());
    }
}
