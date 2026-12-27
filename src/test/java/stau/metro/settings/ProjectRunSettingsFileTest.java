package stau.metro.settings;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// The measurement settings that a project shares end up in `.idea/stau-metro-run.xml` of a real, directory-based
/// project, which the platform deletes when the project stops sharing them (MTR-164).
public class ProjectRunSettingsFileTest extends HeavyPlatformTestCase {

    @Override
    protected boolean isCreateDirectoryBasedProject() {
        return true;
    }

    private Path settingsFile() {
        final String projectFile = getProject().getProjectFilePath();
        assertNotNull(projectFile);
        final Path ideaDirectory = Path.of(projectFile).getParent();
        assertEquals(".idea", ideaDirectory.getFileName().toString());
        return ideaDirectory.resolve(ProjectRunSettings.FILE_NAME);
    }

    public void testTheSettingsAreSavedInTheIdeaDirectory() throws Exception {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(getProject());
        final Path file = settingsFile();
        PlatformTestUtil.saveProject(getProject(), true);
        assertFalse(Files.exists(file));

        store.setShared(new RunSettings(true, false, true, false));
        PlatformTestUtil.saveProject(getProject(), true);

        assertTrue(file.toString(), Files.exists(file));
        final String text = Files.readString(file).replace("\r\n", "\n");
        assertTrue(text, text.contains("""
                  <component name="StauMetroRun" formatVersion="1">
                    <option name="includeGeneratedCode" value="true" />
                    <option name="measureGradleScripts" value="true" />
                    <option name="measureKotlinScripts" value="false" />
                    <option name="measureOtherKotlinPlatforms" value="false" />
                  </component>
                """));

        // saved again unchanged, the file is the same
        PlatformTestUtil.saveProject(getProject(), true);
        assertEquals(text, Files.readString(file).replace("\r\n", "\n"));

        store.setShared(null);
        PlatformTestUtil.saveProject(getProject(), true);

        assertFalse(Files.exists(file));
    }

    // The list of excluded code alone: the file shares no options
    public void testTheListOfExcludedCodeIsSavedWithoutSharingTheOptions() throws Exception {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(getProject());
        final Path file = settingsFile();

        store.setExcluded(ExcludedCode.of(List.of("src/legacy", "**/generated")));
        PlatformTestUtil.saveProject(getProject(), true);

        final String text = Files.readString(file).replace("\r\n", "\n");
        assertTrue(text, text.contains("""
                  <component name="StauMetroRun">
                    <exclude pattern="**/generated" />
                    <exclude pattern="src/legacy" />
                  </component>
                """));

        store.setExcluded(ExcludedCode.NONE);
        PlatformTestUtil.saveProject(getProject(), true);
        assertFalse(Files.exists(file));
    }

    // A file written by hand, in its own order and layout, a newer format and content that is not options are saved as
    // they are, byte for byte, by a project that opens them and saves everything: a save never leaves a checkout
    // dirty, loses the options of a newer version or deletes a file it cannot read. The control, in the same project:
    // a change of the options is saved, in the file read exactly, and refused in the others, which stay as they were.
    // The platform also saves a component only when its state differs from the one it gave after loading, so the first
    // save would leave the file alone even if the component gave back its options in normalised form; the unit tests
    // of ProjectRunSettings hold the component to giving back what it read
    public void testAFileWrittenElsewhereIsSavedAsItIs() throws Exception {
        final Map<String, RunSettings> files = new LinkedHashMap<>();
        files.put("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroRun">
                    <option name="measureKotlinScripts"   value="true"/>
                    <option name="includeGeneratedCode" value="false"/>
                  </component>
                </project>
                """, new RunSettings(false, true, false, false));
        files.put("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroRun" formatVersion="2">
                    <option name="includeGeneratedCode" value="true" />
                    <option name="measureEverything" value="true" />
                  </component>
                </project>
                """, new RunSettings(true, false, false, false));
        files.put("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroRun">
                    <settings generated="true" />
                  </component>
                </project>
                """, null);
        for (Map.Entry<String, RunSettings> entry : files.entrySet()) {
            final Path directory = FileUtil.createTempDirectory("stau-metro-run", null, true).toPath();
            final Path file = directory.resolve(Project.DIRECTORY_STORE_FOLDER).resolve(ProjectRunSettings.FILE_NAME);
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getKey());
            final Disposable lifetime = Disposer.newDisposable();
            try {
                loggedErrors(() -> {
                    final Project opened = PlatformTestUtil.loadAndOpenProject(directory, lifetime);
                    final ProjectRunSettings store = ProjectRunSettings.getInstance(opened);
                    assertEquals(entry.getValue(), store.getShared());
                    PlatformTestUtil.saveProject(opened, true);
                    assertEquals(entry.getKey(), text(file));

                    final RunSettings changed = new RunSettings(true, true, true, true);
                    final boolean exact = !store.isReadOnly();
                    store.setShared(changed);
                    PlatformTestUtil.saveProject(opened, true);
                    if (exact) {
                        assertEquals(changed, store.getShared());
                        final String saved = text(file);
                        assertFalse(saved, entry.getKey().equals(saved));
                        assertTrue(saved, saved.contains(
                                "<option name=\"measureOtherKotlinPlatforms\" value=\"true\" />"));
                    } else {
                        assertEquals(entry.getValue(), store.getShared());
                        assertEquals(entry.getKey(), text(file));
                    }
                }, new ArrayList<>());
                assertTrue(entry.getKey(), Files.exists(file));
            } finally {
                Disposer.dispose(lifetime);
            }
        }
    }

    private static String text(Path file) {
        try {
            return Files.exists(file) ? Files.readString(file) : "(no file)";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
