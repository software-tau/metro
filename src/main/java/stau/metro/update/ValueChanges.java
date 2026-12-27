package stau.metro.update;

import com.intellij.util.text.VersionComparatorUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/// The versions of the plugin that give other values to the same code, for the notification of an update
/// ([UpdateNotice]).
///
/// It is written by hand, and it is the only place to change: add the version in development when a change of the
/// `Unreleased` section of `CHANGELOG.md` gives a metric another value, and correct it if the release gets another
/// number. `ValueChangesTest` fails while this list and the changelog, which says "Some values change although your
/// code does not" in the sections of those versions, do not agree.
public final class ValueChanges {

    /// From the first one that kept the version it was ([PluginUpdate]); what changed before then is in the changelog.
    static final @NonNls List<String> VERSIONS = List.of(
            "0.2.0");

    private ValueChanges() {
    }

    /// Whether the same code can have other values in one version than in an earlier one: some version after the
    /// earlier one, up to the other, changed them.
    public static boolean between(@NotNull @NonNls String earlier, @NotNull @NonNls String later) {
        return VERSIONS.stream().anyMatch(version -> VersionComparatorUtil.compare(version, earlier) > 0
                && VersionComparatorUtil.compare(version, later) <= 0);
    }
}
