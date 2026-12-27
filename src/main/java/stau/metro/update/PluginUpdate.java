package stau.metro.update;

import com.intellij.util.text.VersionComparatorUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.run.PluginVersion;
import stau.metro.run.RunHistory;
import stau.metro.settings.StauMetroConfig;

/// An update of the plugin: the version that ran before in this IDE and the one that runs now.
///
/// The settings of the IDE keep the last version seen ([StauMetroConfig#getLastVersion]) since the one after
/// [#LAST_UNRECORDED]. Before it the plugin did not keep it, but it saved its settings and its history as soon as it
/// was used, and that tells an update from a new installation: without any of them, the plugin is new here.
///
/// @param from the version before
/// @param to   the version that runs now
public record PluginUpdate(@NotNull @NonNls String from, @NotNull @NonNls String to) {

    /// The last version that did not keep in the settings which one it was. An update from any of them counts as from
    /// this one, as nothing tells them apart.
    static final @NonNls String LAST_UNRECORDED = "0.1.6";

    /// What the settings start with in an IDE where they were never saved: the version that runs, since it is new
    /// here, or nothing if an earlier one left its history.
    public static @NotNull @NonNls String versionOfNewSettings() {
        return RunHistory.isAnySaved() ? "" : PluginVersion.get();
    }

    /// The update that nobody was told about, which is then no longer pending: of several projects that open at once,
    /// only one gets it. A version earlier than the last one is no update, and nor is going back to that one.
    ///
    /// @param current the version that runs, as [PluginVersion#get] gives it
    /// @return `null` if there is none
    static @Nullable PluginUpdate claim(@NotNull StauMetroConfig config, @NotNull @NonNls String current) {
        if (!Character.isDigit(current.charAt(0))) {   // unknown
            return null;
        }
        final String seen = config.updateLastVersion(last ->
                VersionComparatorUtil.compare(current, last) > 0 ? current : last);
        final String from = seen.isEmpty() ? LAST_UNRECORDED : seen;
        return VersionComparatorUtil.compare(current, from) > 0 ? new PluginUpdate(from, current) : null;
    }

    /// Whether the editor showed a hint over every method before, however far its values were from their thresholds:
    /// the option that leaves those out, and that is on from the start, is newer than [#LAST_UNRECORDED].
    boolean hadHintsEverywhere() {
        return VersionComparatorUtil.compare(from, LAST_UNRECORDED) <= 0;
    }

    /// Whether the editor explains its values, and the results have a map, only from this update on: both are newer than
    /// [#LAST_UNRECORDED].
    boolean bringsMapAndExplanations() {
        return VersionComparatorUtil.compare(from, LAST_UNRECORDED) <= 0;
    }

    /// Whether the same code can have other values now.
    boolean changesValues() {
        return ValueChanges.between(from, to);
    }
}
