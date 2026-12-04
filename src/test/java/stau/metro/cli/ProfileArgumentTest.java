package stau.metro.cli;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/// Resolves the `--profile` argument against the profiles of the IDE, in the EDT as the command does.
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

        assertSame(complexity, ProfileArgument.resolve("complexity", repository));
        assertSame(complexity, ProfileArgument.resolve("Complexity metrics", repository));
        assertSame(complexity, ProfileArgument.resolve("COMPLEXITY METRICS", repository));
        assertSame(complexity, ProfileArgument.resolve("Métricas de complejidad", repository));
        assertSame(repository.getPrebuiltProfile(CommandOptions.DEFAULT_PROFILE),
                ProfileArgument.resolve(CommandOptions.DEFAULT_PROFILE, repository));
    }

    public void testAUserProfileByName() {
        assertSame(userProfile, ProfileArgument.resolve(userProfile.getName(), repository));
    }

    public void testAProfileFile() throws IOException {
        final Path file = dir.resolve("gate.xml");
        Files.writeString(file, """
                <METRICS_PROFILE name="From a file">
                  <METRIC metricId="method.cc" enabled="true" warnAbove="2" errorAbove="4" />
                </METRICS_PROFILE>
                """);

        final MetricsProfile profile = ProfileArgument.resolve(file.toString(), repository);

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

    private void assertFails(String argument, String expectedInMessage) {
        try {
            ProfileArgument.resolve(argument, repository);
            fail("Resolved " + argument);
        } catch (CommandException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedInMessage));
        }
    }
}
