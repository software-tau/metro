package stau.metro.cli;

import com.intellij.openapi.util.JDOMUtil;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/// Resolves the `--profile` argument against the profiles of the IDE and of the project, in the EDT as the command
/// does.
public class ProfileArgumentTest extends BasePlatformTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile userProfile;
    private Path dir;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        userProfile = repository.createEmptyProfile(repository.generateNewProfileName("cli profile"));
        dir = FileUtil.createTempDirectory("stau-metro-profiles", null, false).toPath();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            repository.deleteProfile(userProfile);
            for (MetricsProfile profile : ProjectProfiles.getInstance(getProject()).getProfiles()) {
                repository.deleteProfile(profile);
            }
            FileUtil.delete(dir.toFile());
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    public void testAnIncludedProfileByIdOrName() {
        final MetricsProfile complexity = repository.getPrebuiltProfile("complexity");
        assertNotNull(complexity);

        assertSame(complexity, ProfileArgument.resolve("complexity", repository, null));
        assertSame(complexity, ProfileArgument.resolve("Complexity metrics", repository, null));
        assertSame(complexity, ProfileArgument.resolve("COMPLEXITY METRICS", repository, null));
        assertSame(complexity, ProfileArgument.resolve("Métricas de complejidad", repository, null));
        assertSame(repository.getPrebuiltProfile(CommandOptions.DEFAULT_PROFILE),
                ProfileArgument.resolve(CommandOptions.DEFAULT_PROFILE, repository, null));
    }

    public void testAUserProfileByName() {
        assertSame(userProfile, ProfileArgument.resolve(userProfile.getName(), repository, null));
    }

    public void testAProfileFile() throws IOException {
        final Path file = dir.resolve("gate.xml");
        Files.writeString(file, """
                <METRICS_PROFILE name="From a file">
                  <METRIC metricId="method.cc" enabled="true" warnAbove="2" errorAbove="4" />
                </METRICS_PROFILE>
                """);

        final MetricsProfile profile = ProfileArgument.resolve(file.toString(), repository, null);

        assertEquals("From a file", profile.getName());
        assertTrue(profile.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY).isEnabled());
        // completed with every other metric, disabled; and not added to the profiles of the IDE
        assertNotNull(profile.getMetricInstance(MethodMetrics.NESTING_DEPTH));
        assertFalse(profile.getMetricInstance(MethodMetrics.NESTING_DEPTH).isEnabled());
        assertNull(repository.getProfileByName("From a file"));
    }

    public void testAFileThatIsNotThereOrNotAProfile() throws IOException {
        assertFails(dir.resolve("missing.xml").toString(), "missing.xml");

        final Path notAProfile = dir.resolve("other.xml");
        Files.writeString(notAProfile, "this is not XML");
        assertFails(notAProfile.toString(), "other.xml");

        // a path without the .xml extension is still a path
        assertFails(dir + File.separator + "profile", "profile");
    }

    public void testAnUnknownNameListsTheIncludedProfiles() {
        assertFails("no such profile", CommandOptions.DEFAULT_PROFILE);
        assertFails("no such profile", "complexity");
    }

    // MTR-118: the profiles of .idea/stau-metro-profiles.xml, shared with the CI
    public void testAProjectProfileByName() throws IOException {
        final ProjectProfiles projectProfiles = ProjectProfiles.getInstance(getProject());
        final MetricsProfile team = repository.createEmptyProfile("Team gate", getProject());

        assertSame(team, ProfileArgument.resolve("Team gate", repository, projectProfiles));
        // by its exact name, as an IDE profile
        assertFails("team gate", "Team gate", projectProfiles);
        // not without the project
        assertFails("Team gate", CommandOptions.DEFAULT_PROFILE, null);
    }

    // The one the team and the CI share goes first, so that every machine measures the same
    public void testAProjectProfileGoesBeforeAnIdeProfileOfTheSameName() throws IOException {
        final MetricsProfile project = repository.createEmptyProfile(userProfile.getName(), getProject());

        assertSame(project, ProfileArgument.resolve(userProfile.getName(), repository,
                ProjectProfiles.getInstance(getProject())));
        assertSame(userProfile, ProfileArgument.resolve(userProfile.getName(), repository, null));
    }

    // An included profile by id goes before a project profile of that name
    public void testAnIncludedProfileByIdGoesBeforeAProjectProfile() throws IOException {
        repository.createEmptyProfile("complexity", getProject());

        assertSame(repository.getPrebuiltProfile("complexity"),
                ProfileArgument.resolve("complexity", repository, ProjectProfiles.getInstance(getProject())));
    }

    // Before the project is opened: what does not depend on it, and a name only when the project has no profiles
    public void testBeforeOpening() throws IOException {
        final Path file = dir.resolve("gate.xml");
        Files.writeString(file, "<METRICS_PROFILE name=\"From a file\" />");
        final MetricsProfile complexity = repository.getPrebuiltProfile("complexity");

        for (boolean withProjectProfiles : new boolean[]{false, true}) {
            assertSame(complexity, ProfileArgument.beforeOpening("complexity", repository, withProjectProfiles));
            assertEquals("From a file",
                    ProfileArgument.beforeOpening(file.toString(), repository, withProjectProfiles).getName());
        }
        assertSame(userProfile, ProfileArgument.beforeOpening(userProfile.getName(), repository, false));
        assertNull(ProfileArgument.beforeOpening(userProfile.getName(), repository, true));
        assertNull(ProfileArgument.beforeOpening("Complexity metrics", repository, true));
        assertNull(ProfileArgument.beforeOpening("no such profile", repository, true));
        try {
            ProfileArgument.beforeOpening("no such profile", repository, false);
            fail("Resolved an unknown name");
        } catch (CommandException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(CommandOptions.DEFAULT_PROFILE));
        }
    }

    public void testAnUnknownNameListsTheProjectProfiles() throws IOException {
        repository.createEmptyProfile("Team gate", getProject());

        final ProjectProfiles projectProfiles = ProjectProfiles.getInstance(getProject());
        assertFails("no such profile", "Team gate", projectProfiles);
        assertFails("no such profile", ProjectProfiles.FILE_NAME, projectProfiles);
        assertFails("no such profile", CommandOptions.DEFAULT_PROFILE, projectProfiles);
    }

    // A file written by hand: the name is there, so "no profile is named so" would not help
    public void testAProjectProfileLeftOutForItsNameSaysSo() throws Exception {
        final ProjectProfiles projectProfiles = ProjectProfiles.getInstance(getProject());
        projectProfiles.loadState(JDOMUtil.load("""
                <component name="StauMetroProfiles" formatVersion="1">
                  <METRICS_PROFILE name="Team &quot;strict&quot;">
                    <METRIC metricId="method.cc" enabled="true" />
                  </METRICS_PROFILE>
                </component>"""));
        try {
            assertFails("Team \"strict\"", "cannot be used because of its name", projectProfiles);
            assertFails("Team \"strict\"", ProjectProfiles.FILE_NAME, projectProfiles);
            // another name that is not valid is not in the file
            assertFails("Team \"loose\"", "No profile is named", projectProfiles);
        } finally {
            projectProfiles.noStateLoaded();
        }
    }

    private void assertFails(String argument, String expectedInMessage) {
        assertFails(argument, expectedInMessage, null);
    }

    private void assertFails(String argument, String expectedInMessage, ProjectProfiles projectProfiles) {
        try {
            ProfileArgument.resolve(argument, repository, projectProfiles);
            fail("Resolved " + argument);
        } catch (CommandException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedInMessage));
        }
    }
}
