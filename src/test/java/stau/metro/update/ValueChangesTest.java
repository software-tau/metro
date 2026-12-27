package stau.metro.update;

import com.intellij.util.text.VersionComparatorUtil;
import junit.framework.TestCase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The list of the versions that change values, and that it and the changelog say the same: whoever forgets one of the
/// two finds out here, before the release.
public class ValueChangesTest extends TestCase {

    private static final Pattern SECTION = Pattern.compile("(?m)^## \\[([^]]+)]");
    private static final String SAID = "**Some values change although your code does not.**";

    public void testTheValuesChangeWithAnyOfTheVersionsInBetween() {
        assertTrue(ValueChanges.between("0.1.6", "0.2.0"));
        assertTrue(ValueChanges.between("0.1.0", "0.3.5"));
        assertFalse(ValueChanges.between("0.1.0", "0.1.6"));
        assertFalse(ValueChanges.between("0.2.0", "0.2.0"));
        assertFalse(ValueChanges.between("0.2.0", "0.2.1"));
        assertFalse(ValueChanges.between("0.2.0", "0.1.6"));
        // not by their letters
        assertFalse(ValueChanges.between("0.10.0", "0.11.0"));
    }

    // The section of the version in development has no number, and the list has the one it is going to have
    public void testTheListAndTheChangelogSayTheSame() throws IOException {
        final String changelog = Files.readString(Path.of("CHANGELOG.md"));
        final List<String> changing = new ArrayList<>();
        boolean unreleased = false;
        String latest = PluginUpdate.LAST_UNRECORDED;
        final Matcher section = SECTION.matcher(changelog);
        final List<Integer> starts = new ArrayList<>();
        final List<String> versions = new ArrayList<>();
        while (section.find()) {
            starts.add(section.start());
            versions.add(section.group(1));
        }
        starts.add(changelog.length());
        for (int i = 0; i < versions.size(); i++) {
            final boolean said = changelog.substring(starts.get(i), starts.get(i + 1)).contains(SAID);
            final String version = versions.get(i);
            if (version.equals("Unreleased")) {
                unreleased = said;
                continue;
            }
            if (VersionComparatorUtil.compare(version, latest) > 0) {
                latest = version;
            }
            if (said && VersionComparatorUtil.compare(version, PluginUpdate.LAST_UNRECORDED) > 0) {
                changing.add(version);
            }
        }
        final String released = latest;

        assertEquals("the released versions of ValueChanges.VERSIONS are those whose section of CHANGELOG.md says "
                + SAID, changing.stream().sorted().toList(), ValueChanges.VERSIONS.stream()
                .filter(version -> VersionComparatorUtil.compare(version, released) <= 0).sorted().toList());
        assertEquals("ValueChanges.VERSIONS has the version in development if the section Unreleased of CHANGELOG.md "
                + "says " + SAID, unreleased ? 1 : 0, ValueChanges.VERSIONS.stream()
                .filter(version -> VersionComparatorUtil.compare(version, released) > 0).count());
    }
}
