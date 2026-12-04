package stau.metro.profile;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.StauLocale;
import stau.metro.testutil.Profiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public class ProfileTransferTest extends BasePlatformTestCase {

    private static final String CYCLOMATIC = "method.cc";

    private MetricsProfileRepository repository;
    private Path directory;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        directory = Files.createTempDirectory("profile-transfer");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            FileUtil.delete(directory.toFile());
        } finally {
            super.tearDown();
        }
    }

    private MetricsProfile read(Path file) throws ProfileTransfer.ImportException {
        return ProfileTransfer.read(file, repository);
    }

    private Path file(String name, String content) throws IOException {
        final Path file = directory.resolve(name);
        Files.writeString(file, content);
        return file;
    }

    private ProfileTransfer.Reason refusal(Path file) {
        try {
            read(file);
            fail("Imported " + file);
            return null;
        } catch (ProfileTransfer.ImportException e) {
            return e.reason();
        }
    }

    public void testAnExportedProfileIsImportedWithItsThresholds() throws Exception {
        final MetricsProfile profile = new MetricsProfile("Team", List.of());
        repository.complete(profile);
        final MetricInstance cyclomatic = profile.getMetricInstance(CYCLOMATIC);
        cyclomatic.setEnabled(true);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        cyclomatic.setThreshold(Side.BELOW, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        final Path file = directory.resolve("team.xml");

        ProfileTransfer.export(profile, file);

        final String text = Files.readString(file);
        assertTrue(text, text.contains("<METRICS_PROFILE name=\"Team\" formatVersion=\"1\">"));
        assertEquals(text, 1, text.split("<METRIC ").length - 1);
        final MetricsProfile imported = read(file);
        assertEquals("Team", imported.getName());
        assertEquals(ProfileOrigin.IDE, imported.getOrigin());
        final MetricInstance read = imported.getMetricInstance(CYCLOMATIC);
        assertTrue(read.isEnabled());
        assertEquals(new ThresholdSetting.Custom(10), read.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals(ThresholdSetting.OFF, read.getThreshold(Side.BELOW, ThresholdLevel.ERROR));
        assertEquals(ThresholdSetting.INHERIT, read.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
        assertEquals(profile.getMetricInstances().size(), imported.getMetricInstances().size());
    }

    // A prebuilt profile is exported under the name it is shown with, and imported as a profile that can be edited
    public void testAPrebuiltProfileIsExportedUnderItsShownName() throws Exception {
        final MetricsProfile quick = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final Path file = directory.resolve("quick.xml");

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            try {
                ProfileTransfer.export(quick, file);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            return null;
        });

        final MetricsProfile imported = read(file);
        assertFalse(imported.isPrebuilt());
        assertEquals(StauLocale.withOverride(Locale.ENGLISH, quick::getName), imported.getName());
        for (MetricInstance instance : quick.getMetricInstances()) {
            assertEquals(instance.getMetric().getId(), instance.isEnabled(),
                    imported.getMetricInstance(instance.getMetric()).isEnabled());
        }
    }

    // The file of an IDE profile, copied from another machine, has no version
    public void testTheFileOfAnIdeProfileIsImported() throws Exception {
        final Path file = file("Old.xml", """
                <METRICS_PROFILE name="Old">
                  <METRIC metricId="method.cc" enabled="true" warnAbove="4.0" />
                  <METRIC metricId="class.loc" enabled="false" />
                </METRICS_PROFILE>""");

        final MetricsProfile imported = read(file);

        assertEquals("Old", imported.getName());
        assertEquals(new ThresholdSetting.Custom(4),
                imported.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    public void testMetricsNoProviderOffersAreKeptOnImportAndExport() throws Exception {
        final Path file = file("unknown.xml", """
                <METRICS_PROFILE formatVersion="1" name="Unknown">
                  <METRIC metricId="zz.unknown-metric" enabled="true" errorBelow="1.0" />
                </METRICS_PROFILE>""");
        final MetricsProfile imported = read(file);
        final Path again = directory.resolve("again.xml");

        ProfileTransfer.export(imported, again);

        final String text = Files.readString(again);
        assertTrue(text, text.contains("<METRIC metricId=\"zz.unknown-metric\" enabled=\"true\" errorBelow=\"1.0\" />"));
    }

    public void testAnImportedProfileCanBeAddedToTheProject() throws Exception {
        final Path file = file("shared.xml", """
                <METRICS_PROFILE formatVersion="1" name="transfer test shared">
                  <METRIC metricId="method.cc" enabled="true" warnAbove="9.0" />
                </METRICS_PROFILE>""");
        final MetricsProfile original = repository.getSelectedProfile();
        final MetricsProfile imported = read(file);

        final MetricsProfile added = repository.duplicateProfile(imported, imported.getName(), getProject());
        try {
            assertTrue(added.isProjectProfile());
            assertSame(added, ProjectProfiles.getInstance(getProject()).getProfile("transfer test shared"));
            assertEquals(new ThresholdSetting.Custom(9),
                    added.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        } finally {
            repository.deleteProfile(added);
            repository.setSelectedProfile(original);
        }
    }

    public void testANewerFormatIsRefused() throws Exception {
        final Path file = file("newer.xml", "<METRICS_PROFILE formatVersion=\"2\" name=\"Newer\" />");
        try {
            read(file);
            fail("A newer format must be refused");
        } catch (ProfileTransfer.ImportException e) {
            assertEquals(ProfileTransfer.Reason.NEWER_FORMAT, e.reason());
            assertEquals(2, e.version());
        }
    }

    public void testWhatIsNotAProfileIsRefused() throws IOException {
        assertEquals(ProfileTransfer.Reason.NOT_A_PROFILE,
                refusal(file("other.xml", "<project version=\"4\"><component name=\"X\" /></project>")));
        assertEquals(ProfileTransfer.Reason.NOT_A_PROFILE, refusal(file("unnamed.xml", "<METRICS_PROFILE />")));
        assertEquals(ProfileTransfer.Reason.NOT_A_PROFILE,
                refusal(file("version.xml", "<METRICS_PROFILE formatVersion=\"x\" name=\"A\" />")));
        assertEquals(ProfileTransfer.Reason.UNREADABLE, refusal(file("broken.xml", "<METRICS_PROFILE")));
        assertEquals(ProfileTransfer.Reason.UNREADABLE, refusal(directory.resolve("missing.xml")));
    }
}
