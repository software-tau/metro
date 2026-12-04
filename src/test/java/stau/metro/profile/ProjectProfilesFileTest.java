package stau.metro.profile;

import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;

import java.nio.file.Files;
import java.nio.file.Path;

/// The project profiles end up in `.idea/stau-metro-profiles.xml` of a real, directory-based project, which the platform
/// deletes when there are none.
public class ProjectProfilesFileTest extends HeavyPlatformTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;

    @Override
    protected boolean isCreateDirectoryBasedProject() {
        return true;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            for (MetricsProfile profile : ProjectProfiles.getInstance(getProject()).getProfiles()) {
                repository.deleteProfile(profile);
            }
            repository.setSelectedProfile(originalSelection);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private Path profilesFile() {
        final String projectFile = getProject().getProjectFilePath();
        assertNotNull(projectFile);
        final Path ideaDirectory = Path.of(projectFile).getParent();
        assertEquals(".idea", ideaDirectory.getFileName().toString());
        return ideaDirectory.resolve(ProjectProfiles.FILE_NAME);
    }

    public void testTheProjectProfilesAreSavedInTheIdeaDirectory() throws Exception {
        final MetricsProfile profile = repository.createEmptyProfile("Team", getProject());
        final MetricInstance cyclomatic = profile.getMetricInstance("method.cc");
        cyclomatic.setEnabled(true);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        MetricsProfileRepository.persistProfile(profile);

        PlatformTestUtil.saveProject(getProject(), true);

        final Path file = profilesFile();
        assertTrue(file.toString(), Files.exists(file));
        final String text = Files.readString(file);
        assertTrue(text, text.contains("<component name=\"StauMetroProfiles\" formatVersion=\"1\">"));
        assertTrue(text, text.contains("<METRICS_PROFILE name=\"Team\">"));
        assertTrue(text, text.contains("<METRIC metricId=\"method.cc\" enabled=\"true\" warnAbove=\"10.0\" />"));

        repository.deleteProfile(profile);
        PlatformTestUtil.saveProject(getProject(), true);

        assertFalse(Files.exists(file));
    }
}
