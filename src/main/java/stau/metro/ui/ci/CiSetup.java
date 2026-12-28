package stau.metro.ui.ci;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.PathUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.ci.CiProject;
import stau.metro.ci.CiTarget;
import stau.metro.ci.GitLabPipeline;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.SharedFilesCheck;
import stau.metro.ui.MetroNotifications;
import stau.metro.ui.ci.SetUpCiDialog.Choices;

import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/// Does what the user chose in [SetUpCiDialog]: writes the file of the job and opens it, leaves in the project what the
/// job needs, and says what is left to do, which is to commit it all. Nothing is committed for the user.
public final class CiSetup {

    private static final @NonNls String GITLAB_FILE = ".gitlab-ci.yml";

    private final Project project;
    private final CiProject facts;
    private final Choices choices;

    public CiSetup(@NotNull Project project, @NotNull CiProject facts, @NotNull Choices choices) {
        this.project = project;
        this.facts = facts;
        this.choices = choices;
    }

    /// The file goes first: if it cannot be written, nothing else changes. Nor is it written for a profile that the
    /// project cannot have, as the job would not find it. From the EDT.
    ///
    /// @param createBaseline measures the project with the profile given and creates its baseline; called only if the
    ///                       user wants one
    public void apply(@NotNull Consumer<@NotNull MetricsProfile> createBaseline) {
        final VirtualFile file;
        final MetricsProfile profile;
        try {
            if (choices.copyName() != null) {
                ProjectProfiles.getInstance(project).checkWritable();
            }
            file = write();
            profile = choices.copyName() == null ? choices.profile() : MetricsProfileRepository.getInstance()
                    .duplicateProfile(choices.profile(), choices.copyName(), project);
        } catch (IOException | IllegalArgumentException e) {
            MetroNotifications.create(NotificationType.ERROR, MetroBundle.message("ci.failed.title"),
                    StringUtil.escapeXmlEntities(String.valueOf(e.getMessage()))).notify(project);
            return;
        }
        if (choices.shareOptions()) {
            ProjectRunSettings.getInstance(project).setShared(RunSettings.ide());
        }
        final SharedFilesCheck shared = SharedFilesCheck.getInstance(project);
        shared.markTold(choices.told());
        // The ones that the user was told about and left as they are, or that the plugin cannot change
        final Set<String> ignored = new HashSet<>(choices.told());
        choices.stopIgnoring().forEach(ignored::remove);
        if (choices.stopIgnoring().isEmpty()) {
            finish(file, List.of(), ignored);
        } else {
            shared.stopIgnoring(choices.stopIgnoring(), outcome -> {
                ignored.addAll(outcome.left());
                finish(file, outcome.changed(), ignored);
            });
        }
        if (choices.baseline()) {
            createBaseline.accept(profile);
        }
    }

    // Undoable, as any change in a file of the project. Between the dialog and here someone may have written the file
    private VirtualFile write() throws IOException {
        final CiTarget target = choices.target();
        final Path path = facts.root().resolve(target.path());
        final VirtualFile there = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
        if (there != null) {
            there.refresh(false, false);
        }
        return WriteCommandAction.writeCommandAction(project).withName(MetroBundle.message("ci.title"))
                .compute(() -> {
                    final String now = there == null || !there.isValid() ? null
                            : StringUtil.convertLineSeparators(VfsUtilCore.loadText(there));
                    if (now == null ? target.existing() != null : !now.equals(target.existing())) {
                        throw new IOException(MetroBundle.message("ci.failed.changed", target.path()));
                    }
                    if (there != null && !target.replaces(choices.text())) {
                        return there;
                    }
                    final VirtualFile directory = VfsUtil.createDirectoryIfMissing(path.getParent().toString());
                    if (directory == null) {
                        throw new IOException(path.getParent().toString());
                    }
                    final VirtualFile file = directory.findOrCreateChildData(this, path.getFileName().toString());
                    VfsUtil.saveText(file, choices.text());
                    return file;
                });
    }

    /// @param changed the files in the directory of the project that changed for Git to see the others
    /// @param ignored the names of the ones that Git ignores, which cannot be committed as the rest
    private void finish(@NotNull VirtualFile file, @NotNull List<@NonNls String> changed,
                        @NotNull Set<@NonNls String> ignored) {
        new OpenFileDescriptor(project, file, 0).navigate(true);
        final List<String> toCommit = new ArrayList<>();
        toCommit.add(choices.target().path());
        toCommit.addAll(changed);
        if (!ignored.contains(ProjectProfiles.FILE_NAME)
                && (choices.copyName() != null || choices.stopIgnoring().contains(ProjectProfiles.FILE_NAME))) {
            toCommit.add(SharedFiles.pathOf(project, ProjectProfiles.FILE_NAME));
        }
        if (!ignored.contains(ProjectRunSettings.FILE_NAME)
                && (choices.shareOptions() || choices.stopIgnoring().contains(ProjectRunSettings.FILE_NAME))) {
            toCommit.add(SharedFiles.pathOf(project, ProjectRunSettings.FILE_NAME));
        }
        final String files = String.join(", ", toCommit.stream().map(StringUtil::escapeXmlEntities).toList());
        // With a baseline that Git ignores there is nothing to wait for before the commit; its notification says so
        final boolean baseline = choices.baseline() && !ignored.contains(ProjectBaseline.FILE_NAME);
        final String include = choices.target().include();
        // The notification folds what does not fit in two lines, so the step that is easier to miss goes first
        final String commit = MetroBundle.message(baseline ? "ci.created.baseline" : "ci.created", files,
                choices.provider().displayName());
        final Notification notification = MetroNotifications.create(NotificationType.INFORMATION,
                MetroBundle.message(include != null ? "ci.include.title"
                        : baseline ? "ci.created.baseline.title" : "ci.created.title"),
                include == null ? commit : textOf(include) + "<br>" + commit);
        if (include != null) {
            notification.addAction(NotificationAction.createSimple(
                    MetroBundle.messagePointer("ci.include.action"), () -> openWith(include)));
        }
        notification.notify(project);
    }

    private @NonNls String textOf(@NonNls String include) {
        final GitLabPipeline pipeline = choices.target().joins();
        return MetroBundle.message(pipeline != null && pipeline.hasInclude() ? "ci.include.item" : "ci.include")
                + "<br><code>" + StringUtil.escapeXmlEntities(include.stripTrailing()).replace(" ", "&nbsp;")
                .replace("\n", "<br>") + "</code>";
    }

    // The caret goes to the end, where a list of its own can be pasted as it is
    private void openWith(String include) {
        CopyPasteManager.getInstance().setContents(new StringSelection(include));
        final VirtualFile file = LocalFileSystem.getInstance().findFileByNioFile(facts.root().resolve(GITLAB_FILE));
        if (file != null) {
            new OpenFileDescriptor(project, file, Integer.MAX_VALUE, 0).navigate(true);
        }
    }
}
