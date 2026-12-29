package stau.metro.settings;

import com.intellij.notification.Notification;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.UIUtil;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.BaselineListener;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;
import stau.metro.testutil.ShownNotifications;

import javax.swing.JCheckBox;
import javax.swing.JComponent;
import java.awt.Component;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// The files of `.idea` that a project shares, in real projects, when they cannot be read: with the markers of a merge
/// conflict, cut or with something else. None of them is ever taken for a missing one, which would lose what it has
/// with the next change.
public class SharedFileTest extends HeavyPlatformTestCase {

    private static final int WAIT_SECONDS = 20;

    private Disposable opened;
    private MetricsProfile selected;

    @Override
    protected boolean isCreateDirectoryBasedProject() {
        return true;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        opened = Disposer.newDisposable();
        selected = MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            Disposer.dispose(opened);
            MetricsProfileRepository.getInstance().setSelectedProfile(selected);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    /// One of the files, with the entries that it can have, told by their names.
    private enum Shared {
        RUN(ProjectRunSettings.FILE_NAME, "StauMetroRun", "    <exclude pattern=\"%s\" />\n",
                "the code that the project excludes is measured") {
            @Override
            List<String> entries(Project project) {
                return ProjectRunSettings.getInstance(project).getExcluded().patterns();
            }

            @Override
            void add(Project project, String entry) {
                final ProjectRunSettings settings = ProjectRunSettings.getInstance(project);
                settings.setExcluded(settings.getExcluded().with(List.of(entry)));
            }

            @Override
            boolean isReadOnly(Project project) {
                return ProjectRunSettings.getInstance(project).isReadOnly();
            }

            @Override
            PersistentStateComponent<Element> component(Project project) {
                return ProjectRunSettings.getInstance(project);
            }
        },
        BASELINE(ProjectBaseline.FILE_NAME, "StauMetroBaseline",
                "    <accepted element=\"%s\" metric=\"method.cc\" value=\"23\" />\n", "no value counts as accepted") {
            @Override
            List<String> entries(Project project) {
                return ProjectBaseline.acceptancesOf(project).all().stream().map(Acceptance::element).toList();
            }

            @Override
            void add(Project project, String entry) {
                ProjectBaseline.getInstance(project).accept(List.of(
                        new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, entry, 23, null)));
            }

            @Override
            boolean isReadOnly(Project project) {
                return !ProjectBaseline.isWritable(project);
            }

            @Override
            PersistentStateComponent<Element> component(Project project) {
                return ProjectBaseline.getInstance(project);
            }
        },
        PROFILES(ProjectProfiles.FILE_NAME, "StauMetroProfiles", "    <METRICS_PROFILE name=\"%s\" />\n",
                "the project profiles are missing") {
            @Override
            List<String> entries(Project project) {
                return ProjectProfiles.getInstance(project).getProfiles().stream().map(MetricsProfile::getName)
                        .toList();
            }

            @Override
            void add(Project project, String entry) {
                try {
                    MetricsProfileRepository.getInstance().createEmptyProfile(entry, project);
                } catch (IOException e) {
                    assertTrue(e.getMessage(), e.getMessage().contains(fileName));
                }
            }

            @Override
            boolean isReadOnly(Project project) {
                return ProjectProfiles.getInstance(project).getFile().isDamaged();
            }

            @Override
            PersistentStateComponent<Element> component(Project project) {
                return ProjectProfiles.getInstance(project);
            }
        };

        final String fileName;
        private final String component;
        private final String entry;
        final String consequence;

        Shared(String fileName, String component, String entry, String consequence) {
            this.fileName = fileName;
            this.component = component;
            this.entry = entry;
            this.consequence = consequence;
        }

        abstract List<String> entries(Project project);

        abstract void add(Project project, String entry);

        abstract boolean isReadOnly(Project project);

        abstract PersistentStateComponent<Element> component(Project project);

        private String component(String content) {
            return "  <component name=\"" + component + "\" formatVersion=\"1\">\n" + content + "  </component>\n";
        }

        private static String file(String component) {
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<project version=\"4\">\n" + component + "</project>\n";
        }

        String with(String... names) {
            final StringBuilder content = new StringBuilder();
            for (final String name : names) {
                content.append(entry.formatted(name));
            }
            return file(component(content.toString()));
        }

        String inConflict(String ours, String theirs) {
            return file(component("<<<<<<< HEAD\n" + entry.formatted(ours) + "=======\n" + entry.formatted(theirs)
                    + ">>>>>>> feature\n"));
        }
    }

    private Path directory() throws IOException {
        final Path directory = FileUtil.createTempDirectory("stau-metro-shared", null, true).toPath();
        Files.createDirectories(directory.resolve(Project.DIRECTORY_STORE_FOLDER));
        return directory;
    }

    private static Path fileOf(Path directory, Shared shared) {
        return directory.resolve(Project.DIRECTORY_STORE_FOLDER).resolve(shared.fileName);
    }

    // A project with its files as given, which are read at once
    private Project open(Path directory) {
        final Project project = PlatformTestUtil.loadAndOpenProject(directory, opened);
        for (final Shared shared : Shared.values()) {
            shared.entries(project);
        }
        return project;
    }

    // As a merge or an editor outside the IDE does
    private static void write(Path file, @Nullable String text) throws IOException {
        if (text == null) {
            Files.delete(file);
        } else {
            Files.writeString(file, text);
        }
    }

    // And the IDE sees it
    private static void change(Path file, @Nullable String text) throws IOException {
        final VirtualFile parent = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file.getParent());
        assertNotNull(parent);
        // the children have to be known for the changes of one to be told
        parent.getChildren();
        write(file, text);
        VfsUtil.markDirtyAndRefresh(false, true, true, parent);
    }

    private static void waitFor(String what, Shared shared, Project project, boolean readOnly, List<String> entries) {
        PlatformTestUtil.waitWithEventsDispatching(() -> shared + ", " + what + ": " + shared.isReadOnly(project) + " "
                + shared.entries(project), () -> shared.isReadOnly(project) == readOnly
                && shared.entries(project).equals(entries), WAIT_SECONDS);
    }

    private static void save(Project project) {
        loggedErrors(() -> PlatformTestUtil.saveProject(project, true));
    }

    public void testAFileThatCannotBeReadIsNeverTakenForAMissingOne() throws Exception {
        for (final Shared shared : Shared.values()) {
            final String whole = shared.with("one", "two");
            for (final String text : List.of(shared.inConflict("one", "two"),
                    whole.substring(0, whole.length() - 30), "",
                    "one, two", whole.replace(shared.component, "Mistake"))) {
                final Path directory = directory();
                final Path file = fileOf(directory, shared);
                write(file, text);
                final Project project = open(directory);

                assertTrue(text, shared.isReadOnly(project));
                assertEquals(text, List.of(), shared.entries(project));
                save(project);
                assertEquals(text, Files.readString(file));

                shared.add(project, "three");
                save(project);

                assertEquals(text, Files.readString(file));
                assertEquals(text, List.of(), shared.entries(project));
            }
        }
    }

    // A file without the component, as the platform leaves one, and an empty component have nothing to lose
    public void testAFileWithoutAnythingIsOneThatCanBeWritten() throws Exception {
        for (final Shared shared : Shared.values()) {
            for (final String text : List.of(Shared.file(""),
                    Shared.file("  <component name=\"" + shared.component + "\" />\n"))) {
                final Path directory = directory();
                write(fileOf(directory, shared), text);
                final Project project = open(directory);
                assertFalse(text, shared.isReadOnly(project));

                shared.add(project, "one");
                save(project);

                assertEquals(List.of("one"), shared.entries(project));
                assertTrue(Files.readString(fileOf(directory, shared)).contains("\"one\""));
            }
        }
    }

    public void testTheUserIsToldOnceWhichFileWhyAndWhatToDo() throws Exception {
        final Path directory = directory();
        for (final Shared shared : Shared.values()) {
            write(fileOf(directory, shared), shared.inConflict("one", "two"));
        }
        final Project project = PlatformTestUtil.loadAndOpenProject(directory, opened);
        final ShownNotifications shown = ShownNotifications.of(project, opened);
        for (final Shared shared : Shared.values()) {
            shared.entries(project);

            final Notification notification = shown.next();
            assertEquals("Stau Metro cannot read a file of the project\n.idea/" + shared.fileName + " cannot be read, "
                    + "because it has a merge conflict that is not resolved. Resolve the conflict in the file.\n"
                    + "Until then, " + shared.consequence + (shared == Shared.RUN
                    ? ", and the measurement options of the IDE apply" : "") + ". Stau Metro does not change the file, "
                    + "and reads it again as soon as it is repaired.", ShownNotifications.textOf(notification));
            assertEquals(List.of("Open the File"), ShownNotifications.actionsOf(notification));

            shared.add(project, "three");
            save(project);
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            assertEquals(List.of(), shown.pending());
        }
    }

    public void testAFileThatBreaksWhileTheProjectIsOpenKeepsWhatItHadUntilItIsRepaired() throws Exception {
        final Path directory = directory();
        for (final Shared shared : Shared.values()) {
            write(fileOf(directory, shared), shared.with("one"));
        }
        final Project project = open(directory);
        final ShownNotifications shown = ShownNotifications.of(project, opened);
        for (final Shared shared : Shared.values()) {
            final Path file = fileOf(directory, shared);
            final String conflict = shared.inConflict("one", "two");
            assertEquals(List.of("one"), shared.entries(project));

            change(file, conflict);

            waitFor("broken", shared, project, true, List.of("one"));
            final Notification notification = shown.next();
            assertTrue(ShownNotifications.textOf(notification), ShownNotifications.textOf(notification)
                    .contains("Until then, what the file had before still applies."));
            // the platform reads the file a moment later, and gives the component nothing
            PlatformTestUtil.waitForAllBackgroundActivityToCalmDown();
            assertEquals(List.of("one"), shared.entries(project));
            shared.add(project, "three");
            save(project);
            assertEquals(conflict, Files.readString(file));

            change(file, shared.with("one", "two"));

            waitFor("repaired", shared, project, false, List.of("one", "two"));
            PlatformTestUtil.waitWithEventsDispatching("the notification stays", notification::isExpired, WAIT_SECONDS);
            shared.add(project, "z");
            save(project);
            assertEquals(List.of("one", "two", "z"), shared.entries(project));
            assertTrue(Files.readString(file).contains("\"two\""));
            assertTrue(Files.readString(file).contains("\"z\""));
            assertEquals(List.of(), shown.pending());
        }
    }

    // As when a merge gives up: the content is again the one that the component has
    public void testAFileThatIsRepairedAsItWasCanBeWrittenAgain() throws Exception {
        final Path directory = directory();
        for (final Shared shared : Shared.values()) {
            write(fileOf(directory, shared), shared.with("one"));
        }
        final Project project = open(directory);
        for (final Shared shared : Shared.values()) {
            final Path file = fileOf(directory, shared);
            change(file, shared.inConflict("one", "two"));
            waitFor("broken", shared, project, true, List.of("one"));

            change(file, shared.with("one"));

            waitFor("repaired", shared, project, false, List.of("one"));
        }
    }

    public void testAFileThatWasBrokenFromTheStartIsReadOnceItIsRepaired() throws Exception {
        final Path directory = directory();
        for (final Shared shared : Shared.values()) {
            write(fileOf(directory, shared), shared.inConflict("one", "two"));
        }
        final Project project = open(directory);
        for (final Shared shared : Shared.values()) {
            final Path file = fileOf(directory, shared);
            waitFor("broken", shared, project, true, List.of());

            change(file, shared.with("one", "two"));

            waitFor("repaired", shared, project, false, List.of("one", "two"));
            save(project);
            assertEquals(shared.with("one", "two"), Files.readString(file));
        }
    }

    // The platform says nothing of either: for it there is no state before nor after
    public void testAFileThatAppearsBrokenAndIsDeletedLater() throws Exception {
        final Path directory = directory();
        final Project project = open(directory);
        for (final Shared shared : Shared.values()) {
            final Path file = fileOf(directory, shared);
            final String conflict = shared.inConflict("one", "two");

            change(file, conflict);

            waitFor("broken", shared, project, true, List.of());
            shared.add(project, "three");
            save(project);
            assertEquals(conflict, Files.readString(file));

            change(file, null);

            waitFor("deleted", shared, project, false, List.of());
            shared.add(project, "three");
            save(project);
            assertEquals(List.of("three"), shared.entries(project));
            assertTrue(Files.readString(file).contains("\"three\""));
        }
    }

    // The state is taken in a background thread, so the user can change something at any moment of it
    public void testAChangeMadeAsSoonAsADeletedFileCanBeWrittenIsKept() throws Exception {
        final Path directory = directory();
        final Project project = open(directory);
        for (final Shared shared : Shared.values()) {
            final Path file = fileOf(directory, shared);
            change(file, shared.inConflict("one", "two"));
            waitFor("broken", shared, project, true, List.of());
            write(file, null);
            final AtomicBoolean changed = new AtomicBoolean();
            final Runnable change = () -> {
                if (!shared.isReadOnly(project) && !changed.getAndSet(true)) {
                    shared.add(project, "three");
                }
            };

            shared.component(project).loadState(new Element("state") {
                @Override
                public List<Element> getChildren() {
                    // the component is reading its new state
                    change.run();
                    return super.getChildren();
                }
            });
            change.run();

            assertTrue(shared + " can be changed", changed.get());
            assertEquals(shared + " keeps the change", List.of("three"), shared.entries(project));
            save(project);
            assertTrue(Files.readString(file).contains("\"three\""));
        }
    }

    public void testAFileThatBreaksAgainWhileItsStateIsTakenCannotBeWritten() throws Exception {
        final Path directory = directory();
        final Project project = open(directory);
        final Path path = fileOf(directory, Shared.BASELINE);
        final String conflict = Shared.BASELINE.inConflict("one", "two");
        // it does not follow the file: only what the test gives it counts
        final Disposable lifetime = Disposer.newDisposable();
        final SharedFile file = new SharedFile(project, ProjectBaseline.FILE_NAME, ProjectBaseline.COMPONENT_NAME,
                "shared.file.without.baseline", new SharedFile.Store() {
            @Override
            public void loadState(@NotNull Element state) {
            }

            @Override
            public void readabilityChanged() {
            }
        }, lifetime);
        Disposer.dispose(lifetime);
        write(path, conflict);
        assertFalse(file.accept(new Element("state"), () -> fail("the state of a broken file is not one")));
        assertTrue(file.isDamaged());
        write(path, null);

        assertTrue(file.accept(new Element("state"), () -> {
            assertFalse("not before the state is taken", file.checkReadable());
            // the component still has what it had before the file broke
            final Element before = new Element("state").addContent(new Element("accepted"));
            assertTrue("a save does not write it", file.toSave(before).getChildren().isEmpty());
            try {
                write(path, conflict);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }));
        assertTrue("broken again", file.isDamaged());

        write(path, null);
        assertTrue(file.accept(new Element("state"), () -> { }));
        assertFalse(file.isDamaged());
    }

    public void testWhatTheFileHadGoesWithAFileThatIsDeletedAfterItBroke() throws Exception {
        final Path directory = directory();
        for (final Shared shared : Shared.values()) {
            write(fileOf(directory, shared), shared.with("one"));
        }
        final Project project = open(directory);
        for (final Shared shared : Shared.values()) {
            final Path file = fileOf(directory, shared);
            change(file, shared.inConflict("one", "two"));
            waitFor("broken", shared, project, true, List.of("one"));
            PlatformTestUtil.waitForAllBackgroundActivityToCalmDown();

            change(file, null);

            waitFor("deleted", shared, project, false, List.of());
            save(project);
            assertFalse(Files.exists(file));
        }
    }

    // A merge in a terminal, and a change here before the IDE looks at the disk
    public void testAFileThatTheIdeHasNotSeenBreakIsNotWritten() throws Exception {
        final Path directory = directory();
        for (final Shared shared : Shared.values()) {
            write(fileOf(directory, shared), shared.with("one"));
        }
        final Project project = open(directory);
        for (final Shared shared : Shared.values()) {
            final Path file = fileOf(directory, shared);
            final String conflict = shared.inConflict("one", "two");
            write(file, conflict);

            shared.add(project, "three");

            assertTrue(shared.isReadOnly(project));
            assertEquals(List.of("one"), shared.entries(project));
            save(project);
            assertEquals(conflict, Files.readString(file));
        }
    }

    public void testAFileThatBreaksBetweenAChangeAndTheSaveIsNotWritten() throws Exception {
        final Path directory = directory();
        for (final Shared shared : Shared.values()) {
            write(fileOf(directory, shared), shared.with("one"));
        }
        final Project project = open(directory);
        for (final Shared shared : Shared.values()) {
            final Path file = fileOf(directory, shared);
            final String conflict = shared.inConflict("one", "two");
            shared.add(project, "three");
            assertFalse(shared.isReadOnly(project));
            write(file, conflict);

            save(project);
            assertEquals(conflict, Files.readString(file));
            save(project);
            assertEquals(conflict, Files.readString(file));
            assertTrue(shared.isReadOnly(project));
        }
    }

    // The editor and the results follow it: a value cannot be accepted meanwhile
    public void testTheListenersAreToldWhenTheFileBreaksAndWhenItIsRepaired() throws Exception {
        final Path directory = directory();
        final Path file = fileOf(directory, Shared.BASELINE);
        write(file, Shared.BASELINE.with("one"));
        final Project project = open(directory);
        final AtomicInteger told = new AtomicInteger();
        project.getMessageBus().connect(opened).subscribe(BaselineListener.TOPIC, told::incrementAndGet);

        change(file, Shared.BASELINE.inConflict("one", "two"));
        PlatformTestUtil.waitWithEventsDispatching("not told", () -> told.get() > 0, WAIT_SECONDS);
        assertFalse(ProjectBaseline.isWritable(project));
        assertEquals(".idea/stau-metro-baseline.xml cannot be read, because it has a merge conflict that is not "
                + "resolved. Resolve the conflict in the file.", ProjectBaseline.readOnlyText(project));

        told.set(0);
        change(file, Shared.BASELINE.with("one"));
        PlatformTestUtil.waitWithEventsDispatching("not told",
                () -> told.get() > 0 && ProjectBaseline.isWritable(project), WAIT_SECONDS);
    }

    public void testTheSettingsPageSaysItAndChangesNothing() throws Exception {
        final Path directory = directory();
        write(fileOf(directory, Shared.RUN), Shared.RUN.inConflict("one", "two"));
        final Project project = open(directory);
        final ProjectRunSettingsConfigurable page = new ProjectRunSettingsConfigurable(project);
        try {
            final JComponent component = page.createComponent();
            page.reset();
            final String text = UIUtil.findComponentsOfType(component, JBLabel.class).stream()
                    .filter(Component::isVisible)
                    .map(label -> StringUtil.removeHtmlTags(StringUtil.notNullize(label.getText())))
                    .filter(each -> each.contains("cannot be read")).findFirst().orElse(null);

            assertEquals(".idea/stau-metro-run.xml cannot be read, because it has a merge conflict that is not "
                    + "resolved. Resolve the conflict in the file. Until then, the code that the project excludes is "
                    + "measured, and "
                    + "the measurement options of the IDE apply.", text);
            assertTrue(UIUtil.findComponentsOfType(component, JCheckBox.class).stream()
                    .noneMatch(JCheckBox::isEnabled));
        } finally {
            page.disposeUIResources();
        }
    }

    // A project stored in a file keeps everything there
    public void testAProjectStoredInAFileThatCannotBeRead() throws Exception {
        final Path directory = FileUtil.createTempDirectory("stau-metro-ipr", null, true).toPath();
        final Path file = directory.resolve("shop.ipr");
        final String text = Shared.file(Shared.RUN.component("    <exclude pattern=\"src/legacy\" />\n"));
        write(file, text);
        final Project project = PlatformTestUtil.loadAndOpenProject(file, opened);
        assertEquals(List.of("src/legacy"), Shared.RUN.entries(project));
        assertFalse(Shared.BASELINE.isReadOnly(project));

        final String conflict = text.replace("    <exclude", "<<<<<<< HEAD\n    <exclude");
        write(file, conflict);
        Shared.RUN.add(project, "src/old");
        Shared.BASELINE.add(project, "p.A.a()");
        save(project);

        assertEquals(conflict, Files.readString(file));
        assertEquals("shop.ipr cannot be read, because it has a merge conflict that is not resolved. Resolve the "
                + "conflict in the file.", ProjectBaseline.readOnlyText(project));
    }
}
