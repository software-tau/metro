package stau.metro.sharing;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
import com.intellij.openapi.ui.TestDialog;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.ProjectProfiles;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.testutil.GitCommands;
import stau.metro.testutil.ShownNotifications;

import java.awt.EventQueue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static stau.metro.testutil.GitCommands.git;
import static stau.metro.testutil.ShownNotifications.actionsOf;
import static stau.metro.testutil.ShownNotifications.press;
import static stau.metro.testutil.ShownNotifications.textOf;

/// What the user reads when Git ignores a file that the team needs, and what Stop Ignoring It does, in a project of a
/// real repository.
public class SharedFilesCheckTest extends HeavyPlatformTestCase {

    private static final String IDEA_IGNORED = "build/\n.idea/\n";

    private Path dir;
    private ShownNotifications notifications;

    @Override
    protected boolean isCreateDirectoryBasedProject() {
        return true;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final String projectFile = Objects.requireNonNull(getProject().getProjectFilePath());
        dir = Path.of(projectFile).getParent().getParent();
        // the platform creates it when it saves the project
        Files.createDirectories(dir);
        git(dir, "init", "-q", "-b", "main");
        notifications = ShownNotifications.of(getProject(), getTestRootDisposable());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            FileEditorManagerEx.getInstanceEx(getProject()).closeAllFiles();
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private SharedFilesCheck shared() {
        return SharedFilesCheck.getInstance(getProject());
    }

    public void testItSaysOnceThatGitIgnoresAFile() throws Exception {
        gitignore(IDEA_IGNORED);
        final String text = """
                Git ignores .idea/stau-metro-baseline.xml
                The rule .idea/ in line 2 of .gitignore keeps this file from the team and the CI.""";

        shared().written(ProjectBaseline.FILE_NAME);
        shared().written(ProjectBaseline.FILE_NAME);

        final Notification notification = notifications.next();
        assertEquals(text, textOf(notification));
        assertEquals(NotificationType.WARNING, notification.getType());
        assertEquals(List.of("Stop Ignoring It"), actionsOf(notification));
        shared().written(ProjectBaseline.FILE_NAME);
        settle();
        assertEquals(List.of(), notifications.pending());

        // Each file has its own
        shared().written(ProjectProfiles.FILE_NAME);
        assertTrue(textOf(notifications.next()).startsWith("Git ignores .idea/stau-metro-profiles.xml\n"));
    }

    // A file that Git sees now is told about if a rule ignores it later
    public void testAFileThatGitSeesSaysNothing() throws Exception {
        gitignore("build/\n");
        shared().written(ProjectBaseline.FILE_NAME);
        settle();
        assertEquals(List.of(), notifications.pending());

        gitignore(IDEA_IGNORED);
        shared().written(ProjectBaseline.FILE_NAME);
        assertNotNull(notifications.next());
    }

    public void testStopIgnoringItChangesTheRuleAndOpensTheFile() throws Exception {
        gitignore(IDEA_IGNORED);
        shared().written(ProjectBaseline.FILE_NAME);

        press(notifications.next(), "Stop Ignoring It");

        final Notification done = notifications.next();
        assertEquals("""
                Git no longer ignores it
                To share it with the team and the CI, commit .gitignore, .idea/stau-metro-baseline.xml.""",
                textOf(done));
        assertEquals(NotificationType.INFORMATION, done.getType());
        final String changed = "build/\n**/.idea/*\n!.idea/stau-metro-baseline.xml\n";
        assertEquals(changed, gitignore());
        assertEquals(List.of(), ignored(ProjectBaseline.FILE_NAME));
        assertEquals(1, ignored(ProjectProfiles.FILE_NAME).size());
        final Editor editor = FileEditorManager.getInstance(getProject()).getSelectedTextEditor();
        assertNotNull(editor);
        assertEquals(changed, editor.getDocument().getText());
        assertEquals(2, editor.getCaretModel().getLogicalPosition().line);

        final FileEditor selected = FileEditorManager.getInstance(getProject()).getSelectedEditor(file());
        final UndoManager undo = UndoManager.getInstance(getProject());
        assertTrue(undo.isUndoAvailable(selected));
        TestDialogManager.setTestDialog(TestDialog.OK,
                getTestRootDisposable());
        undo.undo(selected);
        assertEquals(IDEA_IGNORED, editor.getDocument().getText());
    }

    // The second file only adds its own exception
    public void testTheFilesAreAddedOneAfterAnother() throws Exception {
        gitignore(IDEA_IGNORED);
        shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME));
        notifications.next();

        shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME, ProjectRunSettings.FILE_NAME));

        assertTrue(textOf(notifications.next()).endsWith(
                "commit .gitignore, .idea/stau-metro-baseline.xml, .idea/stau-metro-run.xml."));
        assertEquals("build/\n**/.idea/*\n!.idea/stau-metro-baseline.xml\n!.idea/stau-metro-run.xml\n", gitignore());
    }

    public void testTheLineSeparatorsAreKept() throws Exception {
        gitignore("build/\r\n/.idea/\r\n*.iml\r\n");

        shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME));

        notifications.next();
        assertEquals("build/\r\n/.idea/*\r\n!.idea/stau-metro-baseline.xml\r\n*.iml\r\n", gitignore());
    }

    // The editor may have a text that Git has not read yet
    public void testAGitignoreThatIsNotSaved() throws Exception {
        gitignore(IDEA_IGNORED);
        final Document document = Objects.requireNonNull(FileDocumentManager.getInstance().getDocument(file()));
        WriteCommandAction.runWriteCommandAction(getProject(),
                () -> document.insertString(0, "out/\n"));

        shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME));

        notifications.next();
        assertEquals("out/\nbuild/\n**/.idea/*\n!.idea/stau-metro-baseline.xml\n", gitignore());
    }

    // Git reads the disk, and the IDE may still have the text from before, as when a terminal changes the file
    public void testAGitignoreThatChangedOutsideTheIde() throws Exception {
        gitignore("out/\n");
        assertEquals("out/\n", Objects.requireNonNull(
                FileDocumentManager.getInstance().getDocument(file())).getText());
        GitCommands.write(dir, ".gitignore", IDEA_IGNORED);

        shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME));

        assertEquals("Git no longer ignores it", notifications.next().getTitle());
        assertEquals("build/\n**/.idea/*\n!.idea/stau-metro-baseline.xml\n", gitignore());
    }

    // Git has the last word on whether the change was enough
    public void testAnotherRuleStillIgnoresTheFile() throws Exception {
        gitignore(".idea/\n*.xml\n");

        shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME));

        final Notification notification = notifications.next();
        assertEquals("""
                Git still ignores stau-metro-baseline.xml
                The rule *.xml in line 3 of .gitignore keeps this file from the team and the CI.""", textOf(notification));
        assertEquals(List.of("How to Share It"), actionsOf(notification));
        assertEquals("**/.idea/*\n!.idea/stau-metro-baseline.xml\n*.xml\n", gitignore());
    }

    // A rule that is not of .idea may be there for a reason
    public void testARuleItDoesNotUnderstandIsLeftToTheUser() throws Exception {
        gitignore(".*\n");
        shared().written(ProjectBaseline.FILE_NAME);

        assertEquals(List.of("How to Share It"), actionsOf(notifications.next()));
        shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME));
        notifications.next();
        assertEquals(".*\n", gitignore());
    }

    // It is of the user, not of the project
    public void testAGlobalRuleIsNeverChanged() throws Exception {
        final Path global = GitCommands.write(dir, ".git/of-the-user", ".idea/\n");
        git(dir, "config", "core.excludesFile", global.toString());
        shared().written(ProjectBaseline.FILE_NAME);

        final Notification notification = notifications.next();
        assertTrue(textOf(notification), textOf(notification).endsWith("That rule is yours and not of the repository: "
                + "git add -f .idea/stau-metro-baseline.xml adds the file in spite of it."));
        assertEquals(List.of("How to Share It"), actionsOf(notification));
        shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME));
        notifications.next();
        assertEquals(".idea/\n", Files.readString(global));
        assertFalse(Files.exists(dir.resolve(".gitignore")));
    }

    // The .gitignore of the repository is outside the project
    public void testARuleAboveTheProjectIsNeverChanged() throws Exception {
        final Path repository = dir.getParent();
        FileUtil.delete(dir.resolve(".git").toFile());
        git(repository, "init", "-q", "-b", "main");
        try {
            GitCommands.write(repository, ".gitignore", ".idea/\n");
            shared().written(ProjectBaseline.FILE_NAME);

            final Notification notification = notifications.next();
            assertEquals(List.of("How to Share It"), actionsOf(notification));
            shared().stopIgnoring(List.of(ProjectBaseline.FILE_NAME));
            notifications.next();
            assertEquals(".idea/\n", Files.readString(repository.resolve(".gitignore")));
            assertFalse(Files.exists(dir.resolve(".gitignore")));
        } finally {
            FileUtil.delete(repository.resolve(".git").toFile());
            FileUtil.delete(repository.resolve(".gitignore").toFile());
        }
    }

    public void testTheAnswerComesInTheEdt() throws Exception {
        gitignore(IDEA_IGNORED);
        final AtomicReference<List<SharedFilesCheck.Ignored>> answer = new AtomicReference<>();
        final List<Boolean> threads = new ArrayList<>();

        shared().check(List.of(ProjectBaseline.FILE_NAME, ProjectRunSettings.FILE_NAME), ModalityState.nonModal(),
                ignored -> {
                    threads.add(EventQueue.isDispatchThread());
                    answer.set(ignored);
                });
        assertNull(answer.get());

        PlatformTestUtil.waitWithEventsDispatching("No answer", () -> answer.get() != null, 20);
        assertEquals(List.of(true), threads);
        assertEquals(List.of(ProjectBaseline.FILE_NAME, ProjectRunSettings.FILE_NAME),
                answer.get().stream().map(SharedFilesCheck.Ignored::fileName).toList());
    }

    public void testTheTextsInSpanish() throws Exception {
        gitignore(IDEA_IGNORED);
        final SharedFilesCheck.Ignored ignored = ignored(ProjectBaseline.FILE_NAME).getFirst();

        assertEquals("La regla <code>.idea/</code> de la línea 2 de .gitignore impide que el fichero llegue al equipo "
                + "y al CI.", StauLocale.withOverride(Locale.of("es"),
                () -> shared().explain(ignored)));
    }

    // What a check that has nothing to say needs to end
    private void settle() {
        final List<Object> ended = new ArrayList<>();
        shared().check(List.of(ProjectBaseline.FILE_NAME), ModalityState.nonModal(), ended::add);
        PlatformTestUtil.waitWithEventsDispatching("The check did not end", () -> !ended.isEmpty(), 20);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }

    private List<SharedFilesCheck.Ignored> ignored(String fileName) throws Exception {
        final AtomicReference<List<SharedFilesCheck.Ignored>> answer = new AtomicReference<>();
        shared().check(List.of(fileName), ModalityState.nonModal(), answer::set);
        PlatformTestUtil.waitWithEventsDispatching("No answer", () -> answer.get() != null, 20);
        return answer.get();
    }

    private void gitignore(String text) throws IOException {
        GitCommands.write(dir, ".gitignore", text);
        WriteAction.runAndWait(() -> file().refresh(false, false));
    }

    private String gitignore() throws IOException {
        return Files.readString(dir.resolve(".gitignore"));
    }

    private VirtualFile file() {
        return Objects.requireNonNull(LocalFileSystem.getInstance()
                .refreshAndFindFileByNioFile(dir.resolve(".gitignore")));
    }
}
