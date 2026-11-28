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
}
