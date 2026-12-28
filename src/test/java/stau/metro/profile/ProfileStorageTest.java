package stau.metro.profile;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

public class ProfileStorageTest extends BasePlatformTestCase {

    private Path directory;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        directory = Files.createTempDirectory("profiles");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            FileUtil.delete(directory.toFile());
        } finally {
            super.tearDown();
        }
    }

    private void profileFile(String fileName, String profileName) throws IOException {
        Files.writeString(directory.resolve(fileName),
                "<METRICS_PROFILE name=\"" + profileName + "\"></METRICS_PROFILE>");
    }

    private List<String> load(List<String> warnings) {
        final List<String> names = new ArrayList<>();
        assertEmpty(loggedErrors(() -> {
            for (MetricsProfile profile : ProfileStorage.loadAll(directory.toFile(), id -> null)) {
                names.add(profile.getName());
            }
        }, warnings));
        return names;
    }

    public void testAProfileWithAnInvalidNameIsNotLoaded() throws IOException {
        profileFile("Good.xml", "Good");
        profileFile("Escape.xml", "../x");
        profileFile("Reserved.xml", "CON");
        final List<String> warnings = new ArrayList<>();

        assertEquals(List.of("Good"), load(warnings));
        assertEquals(warnings.toString(), 2, warnings.size());
        assertTrue(warnings.toString(), warnings.getFirst().contains("../x"));
    }

    public void testOfTwoProfilesWithTheSameNameTheOneInItsOwnFileIsKept() throws IOException {
        profileFile("A copy.xml", "Old");
        profileFile("Old.xml", "Old");
        profileFile("Z.xml", "old");
        final List<String> warnings = new ArrayList<>();

        assertEquals(List.of("Old"), load(warnings));
        assertEquals(warnings.toString(), 2, warnings.size());
        assertTrue(warnings.toString(), warnings.stream().allMatch(w -> w.contains("Old.xml")));
    }

    public void testWithoutItsOwnFileTheFirstFileByNameIsKept() throws IOException {
        profileFile("b.xml", "Same");
        profileFile("a.xml", "same");

        assertEquals(List.of("same"), load(new ArrayList<>()));
    }

    private List<String> fileNames() throws IOException {
        try (var files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    private MetricsProfile onlyProfile() {
        final List<MetricsProfile> profiles = ProfileStorage.loadAll(directory.toFile(), id -> null);
        assertEquals(1, profiles.size());
        return profiles.getFirst();
    }

    // R2-11: a profile in a file renamed by hand is deleted from that file, and does not come back on the next start
    public void testDeletingAProfileDeletesTheFileItWasLoadedFrom() throws IOException {
        profileFile("A copy.xml", "X");

        ProfileStorage.delete(directory.toFile(), onlyProfile());

        assertEquals(List.of(), fileNames());
        assertEquals(List.of(), load(new ArrayList<>()));
    }

    // R2-11: saving it writes its own file and removes the one it was loaded from
    public void testSavingAProfileMovesItToItsOwnFile() throws IOException {
        profileFile("A copy.xml", "X");
        final MetricsProfile profile = onlyProfile();

        ProfileStorage.save(directory.toFile(), profile);
        assertEquals(List.of("X.xml"), fileNames());
        ProfileStorage.save(directory.toFile(), profile);
        assertEquals(List.of("X.xml"), fileNames());
        assertEquals(List.of("X"), load(new ArrayList<>()));
    }

    // R2-11: on a file system that ignores case, x.xml and X.xml are the same file, which a save must not delete
    public void testSavingAProfileFromAFileNamedInAnotherCaseKeepsOneFile() throws IOException {
        profileFile("x.xml", "X");

        ProfileStorage.save(directory.toFile(), onlyProfile());

        assertEquals(1, fileNames().size());
        assertTrue(fileNames().toString(), fileNames().getFirst().equalsIgnoreCase("X.xml"));
        assertEquals(List.of("X"), load(new ArrayList<>()));
    }

    private MetricsProfile profileNamed(String name) {
        return ProfileStorage.loadAll(directory.toFile(), id -> null).stream()
                .filter(profile -> profile.getName().equals(name)).findFirst().orElseThrow();
    }

    // Files whose names were swapped by hand: each profile stays in the file that holds it
    public void testSavingAProfileKeepsAnotherInTheFileOfItsName() throws IOException {
        profileFile("A.xml", "B");
        profileFile("B.xml", "A");

        ProfileStorage.save(directory.toFile(), profileNamed("A"));
        ProfileStorage.save(directory.toFile(), profileNamed("B"));

        assertEquals(List.of("A.xml", "B.xml"), fileNames());
        assertEquals(List.of("A", "B"), load(new ArrayList<>()));
    }

    public void testDeletingAProfileKeepsAnotherInTheFileOfItsName() throws IOException {
        profileFile("A.xml", "B");
        profileFile("B.xml", "A");

        ProfileStorage.delete(directory.toFile(), profileNamed("A"));

        assertEquals(List.of("A.xml"), fileNames());
        assertEquals(List.of("B"), load(new ArrayList<>()));
    }

    // A file with a mistake made by hand is not loaded, so its name is free for a new profile, but the file is kept
    public void testANewProfileDoesNotReplaceAFileThatCannotBeRead() throws IOException {
        final Path broken = directory.resolve("X.xml");
        Files.writeString(broken, "<METRICS_PROFILE name=\"X\">");
        final MetricsProfile profile = new MetricsProfile("X", List.of());

        ProfileStorage.save(directory.toFile(), profile);
        ProfileStorage.save(directory.toFile(), profile);

        assertEquals(List.of("X (2).xml", "X.xml"), fileNames());
        assertEquals("<METRICS_PROFILE name=\"X\">", Files.readString(broken));
        assertEquals(List.of("X"), load(new ArrayList<>()));

        ProfileStorage.delete(directory.toFile(), profile);
        assertEquals(List.of("X.xml"), fileNames());
    }

    // What was not read is not in the file any more, but for a metric that is not known, which is written as it was
    public void testASavedProfileHasOnlyTheProblemsThatItsFileHas() throws IOException {
        Files.writeString(directory.resolve("A.xml"), "<METRICS_PROFILE name=\"A\"><METRIC metricId=\"method.cc\" "
                + "enabled=\"true\" warnAbove=\"1O\" /><METRIC metricId=\"zz.unknown\" /></METRICS_PROFILE>");
        final MetricRepository metrics = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = ProfileStorage.loadAll(directory.toFile(), metrics).getFirst();
        assertEquals(List.of(ProfileProblem.Kind.INVALID_VALUE, ProfileProblem.Kind.UNKNOWN_METRIC), kinds(profile));

        ProfileStorage.save(directory.toFile(), profile);

        assertEquals(List.of(ProfileProblem.Kind.UNKNOWN_METRIC), kinds(profile));
        assertEquals(kinds(profile), kinds(ProfileStorage.loadAll(directory.toFile(), metrics).getFirst()));
    }

    private static List<ProfileProblem.Kind> kinds(MetricsProfile profile) {
        return profile.getProblems().stream().map(ProfileProblem::kind).toList();
    }
}
