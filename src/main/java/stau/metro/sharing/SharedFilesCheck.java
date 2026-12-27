package stau.metro.sharing;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.util.BackgroundTaskUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.PathUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.SharedFiles;
import stau.metro.ui.MetroNotifications;
import stau.metro.ui.UserHelp;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// Whether the team gets the files that the plugin writes in `.idea` for it: the project baseline, the project
/// profiles and the shared measurement options. Many repositories ignore `.idea`, and then those files stay on the
/// computer that wrote them without a word from anyone.
///
/// It says so once for each file ([#written]) and, when the rule that ignores the file is one it understands
/// ([IgnoreEdit]) in the `.gitignore` next to `.idea`, it can change it ([#stopIgnoring]). It never changes a file
/// outside the directory of the project. Any other rule is left to the user, with the page of the help that explains
/// how.
@Service(Service.Level.PROJECT)
public final class SharedFilesCheck implements Disposable {

    private static final Logger LOG = Logger.getInstance(SharedFilesCheck.class);
    // Followed by the name of the file: whether the user was told that Git ignores it
    @NonNls
    private static final String TOLD = "stau.metro.told.ignored.";

    private final Project project;

    /// A shared file that Git ignores.
    ///
    /// @param fileName its name in `.idea`
    /// @param rule     the rule that ignores it
    /// @param fixable  whether [SharedFilesCheck#stopIgnoring] can change that rule
    public record Ignored(@NotNull @NonNls String fileName, @NotNull IgnoreRule rule, boolean fixable) {
    }

    /// How it went when Git had to stop ignoring some files.
    ///
    /// @param changed the files in the directory of the project that changed for it, which are to be committed too
    /// @param left    the names of the files that Git still ignores
    public record Outcome(@NotNull List<@NonNls String> changed, @NotNull List<@NonNls String> left) {
    }

    public SharedFilesCheck(@NotNull Project project) {
        this.project = project;
    }

    public static @NotNull SharedFilesCheck getInstance(@NotNull Project project) {
        return project.getService(SharedFilesCheck.class);
    }

    @Override
    public void dispose() {
        // only the parent of the work in course, which ends with it
    }

    /// Looks for the files that Git ignores without making the caller wait, and gives them in the EDT.
    ///
    /// @param fileNames the names of the files in `.idea`, which do not have to exist yet
    /// @param modality  the one of the window that asks, so that the answer reaches a dialog that is open
    public void check(@NotNull Collection<@NonNls String> fileNames, @NotNull ModalityState modality,
                      @NotNull Consumer<@NotNull List<Ignored>> then) {
        final List<String> names = List.copyOf(fileNames);
        BackgroundTaskUtil.executeOnPooledThread(this, () -> {
            final List<Ignored> ignored = ignored(names);
            inEdt(modality, () -> then.accept(ignored));
        });
    }

    /// To be called when a dialog or another notification tells the user that Git ignores the files, and what to do:
    /// [#written] says it no more.
    public void markTold(@NotNull Collection<@NonNls String> fileNames) {
        final PropertiesComponent properties = PropertiesComponent.getInstance(project);
        fileNames.forEach(fileName -> properties.setValue(TOLD + fileName, true));
    }

    /// Whether the user was already told that Git ignores the file, here or in a dialog.
    public boolean wasTold(@NotNull @NonNls String fileName) {
        return PropertiesComponent.getInstance(project).getBoolean(TOLD + fileName);
    }

    /// To be called when the user does something that writes a file that is to be shared: says so, once for each
    /// file and project, if Git ignores it. It returns at once, and does nothing in the CI command.
    public void written(@NotNull @NonNls String fileName) {
        final Application application = ApplicationManager.getApplication();
        if (application.isHeadlessEnvironment() && !application.isUnitTestMode() || wasTold(fileName)) {
            return;
        }
        // Not over the dialog that wrote the file
        check(List.of(fileName), ModalityState.nonModal(), ignored -> {
            if (!ignored.isEmpty() && !wasTold(fileName)) {
                markTold(List.of(fileName));
                final Notification notification = MetroNotifications.create(NotificationType.WARNING,
                        MetroBundle.message("sharing.ignored.title", pathOf(fileName)), explain(ignored.getFirst()));
                notification.addAction(actionFor(ignored, notification));
                notification.notify(project);
            }
        });
    }

    /// Why nobody else gets the file, as HTML: the rule, where it is and, when it is not in the repository, how to add
    /// the file in spite of it.
    public @NotNull @Nls String explain(@NotNull Ignored ignored) {
        final IgnoreRule rule = ignored.rule();
        final String text = MetroBundle.message("sharing.ignored.rule", StringUtil.escapeXmlEntities(rule.pattern()),
                String.valueOf(rule.line()), StringUtil.escapeXmlEntities(nameOf(rule.source())));
        return rule.isShared() ? text : text + " " + MetroBundle.message("sharing.ignored.personal",
                StringUtil.escapeXmlEntities(pathOf(ignored.fileName())));
    }

    /// What the user can do about the files that Git ignores: have the plugin change the rule if it can, else read how
    /// to do it.
    ///
    /// @param shown the notification with the action, whose balloon goes away as its other actions may still be of use
    public @NotNull NotificationAction actionFor(@NotNull List<Ignored> ignored, @NotNull Notification shown) {
        if (ignored.stream().noneMatch(Ignored::fixable)) {
            return MetroNotifications.helpAction("sharing.how.action", UserHelp.SHARED_FILES);
        }
        return NotificationAction.createSimple(MetroBundle.messagePointer("sharing.stop.action"), () -> {
            shown.hideBalloon();
            stopIgnoring(ignored.stream().map(Ignored::fileName).toList());
        });
    }

    /// Changes the `.gitignore` next to `.idea` so that Git sees the files, asks Git again, opens the file to review
    /// it and says how it went. The change can be undone in the editor. Nothing changes if Git no longer ignores the
    /// files or the rule is not one that the plugin understands. Returns at once; from the EDT.
    public void stopIgnoring(@NotNull Collection<@NonNls String> fileNames) {
        stopIgnoring(fileNames, outcome -> {
            if (!outcome.left().isEmpty()) {
                return;
            }
            final String toCommit = Stream.concat(outcome.changed().stream(), fileNames.stream().map(this::pathOf))
                    .map(StringUtil::escapeXmlEntities).collect(Collectors.joining(", "));
            MetroNotifications.create(NotificationType.INFORMATION, MetroBundle.message("sharing.stopped.title"),
                    MetroBundle.message("sharing.stopped", toCommit)).notify(project);
        });
    }

    /// As [#stopIgnoring(Collection)], but it only says so itself if Git still ignores a file.
    ///
    /// @param then told in the EDT how it went, in any case
    public void stopIgnoring(@NotNull Collection<@NonNls String> fileNames, @NotNull Consumer<@NotNull Outcome> then) {
        final List<String> names = List.copyOf(fileNames);
        BackgroundTaskUtil.executeOnPooledThread(this, () -> {
            final List<String> fixable = ignored(names).stream().filter(Ignored::fixable).map(Ignored::fileName)
                    .toList();
            final Path gitignore = fixable.isEmpty() ? null : gitignore();
            final VirtualFile file = gitignore == null ? null
                    : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(gitignore);
            if (file != null) {
                // Git reads the disk, which can have changed without the IDE knowing yet
                file.refresh(false, false);
            }
            final Document document = file == null ? null : ReadAction.computeBlocking(() ->
                    FileDocumentManager.getInstance().getDocument(file));
            inEdt(ModalityState.nonModal(), () -> {
                final boolean changed = document != null && edit(file, document, fixable);
                verify(names, changed ? new OpenFileDescriptor(project, file,
                        IgnoreEdit.lineOf(document.getText(), fixable.getFirst()), 0) : null, then);
            });
        });
    }

    // Whether the text changed, which is then saved for Git to read
    private boolean edit(VirtualFile file, Document document, List<String> fileNames) {
        final String before = document.getText();
        final String after = IgnoreEdit.edited(before, fileNames);
        if (after == null || after.equals(before) || !ReadonlyStatusHandler.ensureFilesWritable(project, file)) {
            return false;
        }
        WriteCommandAction.writeCommandAction(project).withName(MetroBundle.message("sharing.stop.action"))
                .run(() -> document.setText(after));
        FileDocumentManager.getInstance().saveDocument(document);
        return true;
    }

    // Git has the last word: another rule, above or in another file, may still ignore them
    private void verify(List<String> fileNames, @Nullable OpenFileDescriptor changed, Consumer<Outcome> then) {
        check(fileNames, ModalityState.nonModal(), left -> {
            if (changed != null) {
                changed.navigate(true);
            }
            if (!left.isEmpty()) {
                final Ignored first = left.getFirst();
                final String title = MetroBundle.message("sharing.still-ignored.title",
                        PathUtil.getFileName(pathOf(first.fileName())));
                MetroNotifications.create(NotificationType.WARNING, title, explain(first))
                        .addAction(MetroNotifications.helpAction("sharing.how.action", UserHelp.SHARED_FILES))
                        .notify(project);
            }
            then.accept(new Outcome(changed == null ? List.of() : List.of(IgnoreRule.GITIGNORE),
                    left.stream().map(Ignored::fileName).toList()));
        });
    }

    /// The files that Git ignores, of those given. Runs Git, so neither in the EDT nor in a read action. A file that
    /// Git cannot tell about counts as not ignored, since nothing can be said of it.
    public @NotNull List<Ignored> ignored(@NotNull List<@NonNls String> fileNames) {
        final List<Ignored> ignored = new ArrayList<>();
        final Path gitignore = gitignore();
        for (final String fileName : fileNames) {
            final Path file = fileOf(fileName);
            final IgnoreRule rule = file == null ? null : ruleOf(file);
            if (rule != null) {
                ignored.add(new Ignored(fileName, rule,
                        rule.source().equals(gitignore) && IgnoreEdit.understands(rule.pattern())));
            }
        }
        return ignored;
    }

    private @Nullable IgnoreRule ruleOf(Path file) {
        for (final RepositoryProvider provider : RepositoryProvider.EP_NAME.getExtensionList()) {
            try {
                final IgnoreRule rule = provider.ignoreRuleOf(project, file);
                if (rule != null) {
                    return rule;
                }
            } catch (IOException e) {
                LOG.info("Cannot tell whether " + file + " is ignored", e);
            }
        }
        return null;
    }

    // The .gitignore in the directory of the project, whether it exists or not; null for a project stored in a file,
    // which has no .idea
    private @Nullable Path gitignore() {
        final Path directory = SharedFiles.directoryOf(project);
        return directory == null || SharedFiles.isStoredInFile(project) ? null
                : directory.resolve(IgnoreRule.GITIGNORE);
    }

    private @Nullable Path fileOf(String fileName) {
        final Path directory = SharedFiles.directoryOf(project);
        return directory == null ? null : directory.resolve(pathOf(fileName));
    }

    private @NonNls String pathOf(String fileName) {
        return SharedFiles.pathOf(project, fileName);
    }

    // As the user knows the file: from the directory of the project, or else from their home
    private @NonNls String nameOf(Path source) {
        final Path directory = SharedFiles.directoryOf(project);
        return directory != null && source.startsWith(directory) ? directory.relativize(source).toString()
                : Objects.requireNonNull(FileUtil.getLocationRelativeToUserHome(source.toString()));
    }

    private void inEdt(ModalityState modality, Runnable action) {
        ApplicationManager.getApplication().invokeLater(action, modality, project.getDisposed());
    }
}
