package stau.metro.action;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.ex.FileEditorManagerEx;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.ui.UiInterceptors;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.ci.CiProvider;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.GitCommands;
import stau.metro.testutil.ShownNotifications;
import stau.metro.ui.ci.SetUpCiDialog;
import stau.metro.ui.results.MetricsView;
import stau.metro.ui.results.ResultsToolWindow;

import java.awt.datatransfer.DataFlavor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static stau.metro.testutil.GitCommands.git;
import static stau.metro.testutil.ShownNotifications.actionsOf;
import static stau.metro.testutil.ShownNotifications.press;
import static stau.metro.testutil.ShownNotifications.textOf;

/// Set Up Continuous Integration... from the menu to the files that are left to commit, in a project of a real
/// repository.
public class SetUpCiActionTest extends HeavyPlatformTestCase {

    private static final String WORKFLOW = ".github/workflows/metrics.yml";
    private static final String BASELINE = ".idea/stau-metro-baseline.xml";

    private Path dir;
    private ShownNotifications notifications;
    private MetricsProfileRepository repository;
    private MetricsProfile previous;

    @Override
    protected boolean isCreateDirectoryBasedProject() {
        return true;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dir = Path.of(Objects.requireNonNull(getProject().getProjectFilePath())).getParent().getParent();
        Files.createDirectories(dir);
        git(dir, "init", "-q", "-b", "main");
        ResultsToolWindow.register(getProject());
        repository = MetricsProfileRepository.getInstance();
        previous = repository.getSelectedProfile();
        repository.setSelectedProfile(repository.getPrebuiltProfile("quick-health-check"));
        notifications = ShownNotifications.of(getProject(), getTestRootDisposable());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            StauMetroConfig.getInstance().setIncludeGeneratedCode(false);
            repository.setSelectedProfile(previous);
            Objects.requireNonNull(ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID))
                    .getContentManager().removeAllContents(true);
            FileEditorManagerEx.getInstanceEx(getProject()).closeAllFiles();
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    // Runs the action, and accepts the dialog after the user has had it
    private void setUpCi(Consumer<SetUpCiDialog> user) {
        run(dialog -> {
            user.accept(dialog);
            dialog.close(DialogWrapper.OK_EXIT_CODE);
        });
    }

    private void run(Consumer<SetUpCiDialog> user) {
        UiInterceptors.register(new UiInterceptors.UiInterceptor<>(SetUpCiDialog.class) {
            @Override
            protected void doIntercept(SetUpCiDialog dialog) {
                user.accept(dialog);
            }
        });
        final AnAction action = action();
        final AnActionEvent event = event(SimpleDataContext.getProjectContext(getProject()));
        action.update(event);
        assertTrue(event.getPresentation().isEnabled());
        action.actionPerformed(event);
    }

    private static AnAction action() {
        return Objects.requireNonNull(ActionManager.getInstance().getAction("StauMetro.SetUpCi"));
    }

    private static AnActionEvent event(DataContext context) {
        return AnActionEvent.createEvent(context, action().getTemplatePresentation().clone(),
                ActionPlaces.ACTION_SEARCH, ActionUiKind.NONE, null);
    }

    public void testItIsFoundByItsNameAndNeedsAProject() {
        assertEquals("Set Up Continuous Integration...", action().getTemplateText());
        final AnActionEvent event = event(DataContext.EMPTY_CONTEXT);
        assertNull(event.getData(CommonDataKeys.PROJECT));
        action().update(event);
        assertFalse(event.getPresentation().isEnabled());
    }

    public void testTheFileIsWrittenAndOpenedAndTheNextStepSaid() throws Exception {
        setUpCi(dialog -> dialog.baselineBox().setSelected(false));

        final Notification notification = notifications.next();
        assertEquals("""
                The job is ready to commit
                Commit .github/workflows/metrics.yml and push. GitHub Actions runs the job from then on.""",
                textOf(notification));
        assertEquals(List.of(), actionsOf(notification));
        assertTrue(read(WORKFLOW).startsWith("# Measures the code with Stau Metro."));
        final VirtualFile[] open = FileEditorManager.getInstance(getProject()).getSelectedFiles();
        assertEquals(1, open.length);
        assertEquals("metrics.yml", open[0].getName());
        assertTrue(UndoManager.getInstance(getProject()).isUndoAvailable(null));
        assertTrue(ProjectBaseline.acceptancesOf(getProject()).isEmpty());
    }

    public void testCancellingItWritesNothing() {
        run(dialog -> dialog.close(DialogWrapper.CANCEL_EXIT_CODE));

        assertFalse(Files.exists(dir.resolve(".github")));
        assertEquals(List.of(), notifications.pending());
    }

    // What the first run of the job would fail with is accepted, and Git sees the file that says so
    public void testTheBaselineAndTheGitignore() throws Exception {
        GitCommands.write(dir, ".gitignore", ".idea/\n");
        addClassBeyondAThreshold();
        setUpCi(dialog -> {
            assertTrue(dialog.baselineBox().isSelected());
            assertTrue(dialog.stopIgnoringBox().isVisible());
            assertEquals("Stop ignoring stau-metro-baseline.xml in Git", dialog.stopIgnoringBox().getText());
        });

        final Notification first = notifications.next();
        final Notification second = notifications.next();
        final boolean inOrder = textOf(first).startsWith("The job is ready");
        assertEquals("""
                The job is ready, and its baseline is on the way
                When the baseline is created, commit it with .github/workflows/metrics.yml, .gitignore and push. \
                GitHub Actions runs the job from then on.""",
                textOf(inOrder ? first : second));
        final Notification created = inOrder ? second : first;
        assertTrue(textOf(created), textOf(created).startsWith("Baseline created\n"));
        assertEquals("it is already being set up", List.of("Undo"), actionsOf(created));
        assertFalse(ProjectBaseline.acceptancesOf(getProject()).isEmpty());
        assertEquals("**/.idea/*\n!" + BASELINE + "\n", read(".gitignore"));
        git(dir, "add", "-N", "--", GitCommands.write(dir, BASELINE, "<project/>").toString());
    }

    // A profile that only the IDE has would make the job fail with an error
    public void testAnIdeProfileGoesWithACopyInTheProject() throws Exception {
        final MetricsProfile mine = repository.createEmptyProfile(repository.generateNewProfileName("Strict & mine"));
        try {
            setUpCi(dialog -> {
                assertEquals("This profile is only in your IDE, where the job cannot see it. A copy named "
                        + mine.getName() + " is saved in the project, and you use it from then on.",
                        dialog.profileText());
                assertTrue(dialog.previewText().contains("--profile \"" + mine.getName() + "\""));
                dialog.baselineBox().setSelected(false);
            });

            assertTrue(textOf(notifications.next()).contains(
                    "Commit .github/workflows/metrics.yml, .idea/stau-metro-profiles.xml and push."));
            assertNotNull(ProjectProfiles.getInstance(getProject()).getProfile(mine.getName()));
            assertTrue(repository.getSelectedProfile(getProject()).isProjectProfile());
            assertEquals("the dialog said it already", List.of(), notifications.pending());
        } finally {
            repository.deleteProfile(mine);
        }
    }

    public void testTheMeasurementOptionsAreSharedIfTheyAreNotTheDefaultOnes() {
        StauMetroConfig.getInstance().setIncludeGeneratedCode(true);
        setUpCi(dialog -> {
            assertTrue(dialog.optionsBox().isSelected());
            dialog.baselineBox().setSelected(false);
        });

        assertTrue(textOf(notifications.next()).contains(".idea/stau-metro-run.xml"));
        assertEquals(new RunSettings(true, false, false, false), ProjectRunSettings.sharedOf(getProject()));
    }

    // One check box for all of them, with their names under it, where they fit
    public void testSeveralFilesThatGitIgnores() throws Exception {
        GitCommands.write(dir, ".gitignore", "target/\n.idea/\n");
        StauMetroConfig.getInstance().setIncludeGeneratedCode(true);
        final MetricsProfile mine = repository.createEmptyProfile(repository.generateNewProfileName("Strict"));
        try {
            setUpCi(dialog -> {
                assertEquals("Stop ignoring in Git the 3 files that the job needs", dialog.stopIgnoringBox().getText());
                dialog.baselineBox().doClick();
                assertEquals("Stop ignoring in Git the 2 files that the job needs", dialog.stopIgnoringBox().getText());
                assertEquals("The rule .idea/ in .gitignore makes Git ignore stau-metro-profiles.xml, "
                        + "stau-metro-run.xml.", dialog.stopIgnoringText());
            });

            final String said = textOf(notifications.next());
            assertTrue(said, said.contains("Commit .github/workflows/metrics.yml, .gitignore, "
                    + ".idea/stau-metro-profiles.xml, .idea/stau-metro-run.xml and push."));
            assertEquals("target/\n**/.idea/*\n!.idea/stau-metro-profiles.xml\n!.idea/stau-metro-run.xml\n",
                    Files.readString(dir.resolve(".gitignore")));
        } finally {
            repository.deleteProfile(mine);
        }
    }

    // The job is there all the same, so it is opened and said what to do with it, but for the file that Git does not see
    public void testAnotherRuleStillIgnoresTheFiles() throws Exception {
        GitCommands.write(dir, ".gitignore", ".idea/\n");
        GitCommands.write(dir, ".git/info/exclude", "/.idea/\n");
        StauMetroConfig.getInstance().setIncludeGeneratedCode(true);
        setUpCi(dialog -> {
            assertEquals("Stop ignoring in Git the 2 files that the job needs", dialog.stopIgnoringBox().getText());
            dialog.baselineBox().doClick();
        });

        assertEquals("Git still ignores stau-metro-run.xml", notifications.next().getTitle());
        assertEquals("""
                The job is ready to commit
                Commit .github/workflows/metrics.yml, .gitignore and push. GitHub Actions runs the job from then \
                on.""", textOf(notifications.next()));
        assertEquals("metrics.yml", Objects.requireNonNull(
                FileEditorManager.getInstance(getProject()).getSelectedEditor()).getFile().getName());
    }

    public void testAPipelineOfGitLabStaysAndIsToldWhatToInclude() throws Exception {
        git(dir, "remote", "add", "origin", "git@gitlab.example.com:a/b.git");
        GitCommands.write(dir, ".gitlab-ci.yml", "build:\n  script: make\n");
        setUpCi(dialog -> {
            assertTrue(dialog.providerButton(CiProvider.GITLAB).isSelected());
            assertEquals("Creates .gitlab/stau-metro.yml", dialog.fileText());
            dialog.baselineBox().setSelected(false);
        });

        final Notification notification = notifications.next();
        assertEquals("One step left: include the job in .gitlab-ci.yml", notification.getTitle());
        assertEquals("GitLab only reads that file. Add these lines to it:<br><code>include:<br>"
                + "&nbsp;&nbsp;-&nbsp;local:&nbsp;/.gitlab/stau-metro.yml</code><br>"
                + "Commit .gitlab/stau-metro.yml and push. GitLab CI/CD runs the job from then on.",
                notification.getContent());
        assertEquals("build:\n  script: make\n", read(".gitlab-ci.yml"));
        press(notification, "Copy and Open .gitlab-ci.yml");
        assertEquals("include:\n  - local: /.gitlab/stau-metro.yml\n",
                CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor));
        assertEquals(".gitlab-ci.yml", FileEditorManager.getInstance(getProject()).getSelectedFiles()[0].getName());
    }

    public void testTheFileOfThePluginIsReplacedAndOneThatChangedMeanwhileIsNot() throws Exception {
        setUpCi(dialog -> dialog.baselineBox().setSelected(false));
        notifications.next();
        final String before = read(WORKFLOW);

        setUpCi(dialog -> {
            assertEquals(WORKFLOW + " is already like this", dialog.fileText());
            assertEquals("Open File", dialog.okText());
            dialog.changedFilesBox().doClick();
            assertEquals("Replaces " + WORKFLOW + ", which has another job of Stau Metro", dialog.fileText());
            assertEquals("Replace File", dialog.okText());
            assertTrue(dialog.offersToCompare());
            dialog.baselineBox().setSelected(false);
        });
        notifications.next();
        final String replaced = read(WORKFLOW);
        assertFalse(before.equals(replaced));
        assertTrue(replaced.contains("--changed-since"));

        setUpCi(dialog -> {
            dialog.changedFilesBox().doClick();
            dialog.baselineBox().setSelected(false);
            GitCommands.write(dir, WORKFLOW, "mine\n");
        });
        final Notification failed = notifications.next();
        assertEquals(NotificationType.ERROR, failed.getType());
        assertTrue(textOf(failed), textOf(failed).startsWith("The job was not created\n" + WORKFLOW + " has changed"));
        assertEquals("mine\n", read(WORKFLOW));
    }

    // A method that the quick profile reports for its complexity
    private void addClassBeyondAThreshold() throws Exception {
        final VirtualFile root = Objects.requireNonNull(LocalFileSystem.getInstance()
                .refreshAndFindFileByNioFile(Files.createDirectories(dir.resolve("src"))));
        final StringBuilder method = new StringBuilder("class A { int m(int a) {\n");
        for (int i = 0; i < 60; i++) {
            method.append("if (a == ").append(i).append(") { a++; }\n");
        }
        GitCommands.write(dir, "src/A.java", method.append("return a; } }\n").toString());
        root.refresh(false, true);
        PsiTestUtil.addSourceRoot(getModule(), root);
    }

    private String read(String path) throws Exception {
        return Files.readString(dir.resolve(path));
    }
}
