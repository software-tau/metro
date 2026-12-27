package stau.metro.ui.results;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.IgnoreRule;
import stau.metro.sharing.RepositoryProvider;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.Languages;
import stau.metro.testutil.ShownBalloons;
import stau.metro.testutil.ShownNotifications;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.LoggedErrors.loggedErrors;
import static stau.metro.testutil.ShownNotifications.actionsOf;
import static stau.metro.testutil.ShownNotifications.press;
import static stau.metro.testutil.ShownNotifications.textOf;

/// What the plugin says after excluding code from the metrics or including it again, always in one notification, and
/// what Undo gives back.
public class ExcludedCodeChangeTest extends BasePlatformTestCase {

    private static final String TOLD = "stau.metro.told.ignored." + ProjectRunSettings.FILE_NAME;

    private ShownBalloons balloons;
    private ShownNotifications notifications;
    private ProjectRunSettings settings;
    private String list;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        settings = ProjectRunSettings.getInstance(getProject());
        ExcludedPaths.set(getProject(), getTestRootDisposable(), "a", "b");
        balloons = ShownBalloons.of(getProject(), getTestRootDisposable());
        notifications = ShownNotifications.of(getProject(), getTestRootDisposable());
        list = SharedFiles.pathOf(getProject(), ProjectRunSettings.FILE_NAME);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            PropertiesComponent.getInstance(getProject()).unsetValue(TOLD);
            settings.noStateLoaded();
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    // As a .gitignore of the user would, which the plugin does not change
    private void ignoreTheList() {
        RepositoryProvider.EP_NAME.getPoint().registerExtension(new RepositoryProvider() {
            @Override
            public @NotNull List<String> remoteUrls(@NotNull Project project) {
                return List.of();
            }

            @Override
            public Path repositoryOf(@NotNull Path file) {
                return null;
            }

            @Override
            public IgnoreRule ignoreRuleOf(@NotNull Project project, @NotNull Path file) {
                return new IgnoreRule(Path.of("/rules/.gitignore"), 2, ".idea/");
            }
        }, getTestRootDisposable());
    }

    public void testItSaysWhatItExcludedAndWhatToDoNext() {
        ExcludedCodeChange.exclude(getProject(), List.of("src/legacy", "src/R&D", "c", "d", "e"));

        assertEquals(List.of("a", "b", "c", "d", "e", "src/R&D", "src/legacy"), settings.getExcluded().patterns());
        final Notification notification = notifications.next();
        assertEquals("Excluded from the metrics\nsrc/legacy, src/R&D, c, and 2 more\nCommit " + list
                + " so that the team and the CI leave it out too.", textOf(notification));
        assertEquals(NotificationType.INFORMATION, notification.getType());
        assertEquals(List.of("Undo"), actionsOf(notification));
        assertEquals("nothing else", List.of(), notifications.pending());
        assertEquals(List.of(), balloons.texts());
        assertNull("it does not share the options", settings.getShared());
    }

    // The list may have changed since, in the settings or with a second click
    public void testUndoTakesBackOnlyItsOwnChange() {
        ExcludedCodeChange.exclude(getProject(), List.of("b", "c"));
        settings.setExcluded(settings.getExcluded().with(List.of("later")));
        press(notifications.next(), "Undo");
        assertEquals(List.of("a", "b", "later"), settings.getExcluded().patterns());

        ExcludedCodeChange.include(getProject(), List.of("a"));
        assertEquals(List.of("b", "later"), settings.getExcluded().patterns());
        final Notification again = notifications.next();
        assertEquals("Included in the metrics again\na\nCommit " + list
                + " so that the team and the CI measure it again too.", textOf(again));
        press(again, "Undo");
        assertEquals(List.of("a", "b", "later"), settings.getExcluded().patterns());
        assertTrue(again.isExpired());
    }

    // Both things in one message, and why only the first time
    public void testAListThatGitIgnoresIsOfThisComputer() {
        ignoreTheList();
        ExcludedCodeChange.exclude(getProject(), List.of("c"));

        final Notification first = notifications.next();
        assertEquals("Excluded, but Git ignores the list\nThe list is in " + list + ". The rule .idea/ in line 2 of "
                        + "/rules/.gitignore keeps this file from the team and the CI.\nc",
                textOf(first));
        assertEquals(NotificationType.WARNING, first.getType());
        assertEquals(List.of("How to Share It", "Undo"), actionsOf(first));
        assertEquals(List.of(), notifications.pending());

        ExcludedCodeChange.exclude(getProject(), List.of("d"));
        final Notification second = notifications.next();
        assertEquals("Excluded from the metrics\nOnly on this computer, because Git ignores " + list + ".\nd", textOf(second));
        assertEquals(NotificationType.INFORMATION, second.getType());
        assertEquals(List.of("How to Share It", "Undo"), actionsOf(second));

        ExcludedCodeChange.include(getProject(), List.of("c", "d"));
        final Notification included = notifications.next();
        assertEquals("Included in the metrics again\nc, d", textOf(included));
        assertEquals(List.of("Undo"), actionsOf(included));
    }

    public void testInSpanish() {
        Languages.spanish(() -> {
            ExcludedCodeChange.exclude(getProject(), List.of("c"));
            assertEquals("Excluido de las métricas\nc\nSube " + list + " al control de versiones para que el equipo y el "
                    + "CI tampoco lo midan.",
                    textOf(notifications.next()));
        });
    }

    // It would lose what this version cannot read
    public void testAFileThatIsNotReadExactlyIsNotChanged() throws Exception {
        final Element newer = JDOMUtil.load("""
                <component name="StauMetroRun">
                  <exclude pattern="a" />
                  <include pattern="a/b" />
                </component>
                """);
        loggedErrors(() -> settings.loadState(newer), new ArrayList<>());

        ExcludedCodeChange.exclude(getProject(), List.of("c"));

        assertEquals(ExcludedCode.of(List.of("a")), settings.getExcluded());
        assertTrue(balloons.texts().getFirst(), balloons.texts().getFirst()
                .startsWith("The list of excluded code is not changed."));
        assertEquals(List.of(MetricsView.TOOL_WINDOW_ID), balloons.toolWindows());
        assertEquals(List.of(), notifications.pending());
    }
}
