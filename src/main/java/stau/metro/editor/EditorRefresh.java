package stau.metro.editor;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.hints.declarative.impl.DeclarativeInlayHintsPassFactory;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.ProfileChangeListener;
import stau.metro.profile.ProfileSelectionListener;

import java.util.function.Predicate;

/// Highlights the open files again when what the hints and the inspection show changes without an edit: a profile is
/// saved or reloaded, another one is selected, the plugin language changes, or which code is new ([NewCode]) does. Registered in `plugin.xml` as a
/// listener of `MetricsProfileRepository.PROFILE_CHANGED` and `PROFILE_SELECTED`.
public final class EditorRefresh implements ProfileChangeListener, ProfileSelectionListener {

    private static final @NonNls String REASON = "Stau Metro thresholds, language or new code changed";

    @Override
    public void profileChanged(@NotNull String profileName) {
        restartHighlighting();
    }

    @Override
    public void profileSelected(@NotNull MetricsProfile profile) {
        restartHighlighting();
    }

    /// Restarts the highlighting of the open projects; from any thread.
    public static void restartHighlighting() {
        restartHighlighting(project -> true);
    }

    /// Restarts the highlighting of the open projects that the filter accepts; from any thread.
    public static void restartHighlighting(@NotNull Predicate<Project> filter) {
        for (final Project project : ProjectManager.getInstance().getOpenProjects()) {
            if (!project.isDisposed() && filter.test(project)) {
                restart(project, REASON);
            }
        }
    }

    /// Highlights an open file of the project again because other code of it is new; in a background thread, outside a
    /// read action.
    public static void newCodeChanged(@NotNull Project project, @NotNull VirtualFile changed) {
        ReadAction.runBlocking(() -> {
            final PsiFile file = project.isDisposed() || !changed.isValid() ? null
                    : PsiManager.getInstance(project).findFile(changed);
            if (file != null) {
                DaemonCodeAnalyzer.getInstance(project).restart(file, REASON);
            }
        });
        ApplicationManager.getApplication().invokeLater(() -> {
            recomputeHints(project, changed);
            project.getMessageBus().syncPublisher(FileMetricsListener.TOPIC).newCodeChanged();
        }, project.getDisposed());
    }

    /// Restarts the highlighting of the project, hints included; from any thread. The platform computes the hints of an
    /// editor again only when the code has changed since the last time, whatever restarts the highlighting, so each
    /// editor has to be told to forget that.
    static void restart(@NotNull Project project, @NonNls @NotNull String reason) {
        DaemonCodeAnalyzer.getInstance(project).restart(reason);
        refreshHints(project);
    }

    /// Computes the hints of the open editors of the project again, and tells whoever else shows the values of its files
    /// ([FileMetricsListener]); from any thread.
    static void refreshHints(@NotNull Project project) {
        final Application application = ApplicationManager.getApplication();
        if (application.isDispatchThread()) {
            recomputeAndTell(project);
        } else {
            application.invokeLater(() -> recomputeAndTell(project), project.getDisposed());
        }
    }

    private static void recomputeAndTell(Project project) {
        recomputeHints(project, null);
        project.getMessageBus().syncPublisher(FileMetricsListener.TOPIC).fileMetricsChanged();
    }

    // Those of the editors of a file, or of all if there is none
    private static void recomputeHints(Project project, @Nullable VirtualFile file) {
        for (final Editor editor : EditorFactory.getInstance().getAllEditors()) {
            if (editor.getProject() == project && !editor.isDisposed()
                    && (file == null || file.equals(editor.getVirtualFile()))) {
                DeclarativeInlayHintsPassFactory.Companion.scheduleRecompute(editor, project);
            }
        }
    }
}
