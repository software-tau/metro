package stau.metro.run;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.ListTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.settings.RunSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/// Says that two runs were not measured in the same way, so that their values can differ although the code has not
/// changed: with another version of the plugin, another list of excluded code or other measurement options. In plain
/// text, for the IDE and the CI command, all of it in one message.
public final class MeasurementTexts {

    private MeasurementTexts() {
    }

    // The texts of the bundle, in the language of the plugin or in English
    private interface Words {
        String of(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key, Object... params);
    }

    /// What the results say above them while they are compared with others.
    ///
    /// @return `null` if both were measured in the same way
    public static @Nullable @Nls String ofComparison(@NotNull MetricsRun run, @NotNull MetricsRun before) {
        final List<String> differences =
                differences(MetroBundle::message, "measurement.other.version", run, before);
        return differences.isEmpty() ? null
                : MetroBundle.message(canMissElements(run, before) ? "measurement.other.elements"
                : "measurement.other.values", ListTexts.enumerate(differences));
    }

    /// The warning of the CI command about its snapshot, with what to do.
    ///
    /// @return `null` if both were measured in the same way
    public static @Nullable @Nls String ofSnapshot(@NotNull MetricsRun run, @NotNull MetricsRun snapshot) {
        final List<String> differences =
                differences(MetroBundle::message, "cli.warning.snapshot-measurement.version", run, snapshot);
        return differences.isEmpty() ? null
                : ofSnapshot(MetroBundle::message, ListTexts.enumerate(differences), canMissElements(run, snapshot))
                + ' ' + MetroBundle.message("cli.warning.snapshot-measurement.fix");
    }

    /// The same without what to do, in English whatever the language of the plugin is: for the Markdown summary.
    ///
    /// @return `null` if both were measured in the same way
    public static @Nullable @NonNls String englishOfSnapshot(@NotNull MetricsRun run, @NotNull MetricsRun snapshot) {
        final List<@NonNls String> differences =
                differences(MetroBundle::english, "cli.warning.snapshot-measurement.version", run, snapshot);
        return differences.isEmpty() ? null : ofSnapshot(MetroBundle::english,
                ListTexts.enumerateInEnglish(differences), canMissElements(run, snapshot));
    }

    private static String ofSnapshot(Words words, String differences, boolean elements) {
        return words.of(elements ? "cli.warning.snapshot-measurement.elements"
                : "cli.warning.snapshot-measurement.values", differences);
    }

    // Another version gives other values to the same elements; the list of excluded code and the options decide which
    // files are measured, so that an element may be in only one of the runs
    private static boolean canMissElements(MetricsRun run, MetricsRun before) {
        return run.hasOtherExcludedCodeThan(before) || !run.optionsOnlyInOneOf(before).isEmpty();
    }

    // "Stau Metro 0.1.6 (these, with 0.2.0)", "another list of excluded code", "other options (generated code)": the
    // reasons of [LeftOut#between], all of them
    private static List<String> differences(Words words,
                                            @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String version,
                                            MetricsRun run, MetricsRun before) {
        final List<String> differences = new ArrayList<>(3);
        if (run.hasOtherVersionThan(before)) {
            differences.add(words.of(version, before.getPluginVersion(), run.getPluginVersion()));
        }
        if (run.hasOtherExcludedCodeThan(before)) {
            differences.add(words.of("measurement.other.excluded-code"));
        }
        final Set<RunSettings.Option> options = run.optionsOnlyInOneOf(before);
        if (!options.isEmpty()) {
            differences.add(words.of("measurement.other.options", options.stream().sorted()
                    .map(option -> nameOf(words, option)).collect(Collectors.joining(", "))));
        }
        return differences;
    }

    private static String nameOf(Words words, RunSettings.Option option) {
        return switch (option) {
            case GENERATED_CODE -> words.of("measurement.option.generated-code");
            case KOTLIN_SCRIPTS -> words.of("measurement.option.kotlin-scripts");
            case GRADLE_SCRIPTS -> words.of("measurement.option.gradle-scripts");
            case OTHER_KOTLIN_PLATFORMS -> words.of("measurement.option.other-kotlin-platforms");
        };
    }

    /// Which runs of the history are left out and why: "Runs left out: another version of the plugin (3)".
    ///
    /// @param leftOut how many there are of each reason, without zeros
    /// @return `null` when there is none
    public static @Nullable @Nls String ofLeftOut(@NotNull Map<LeftOut, Integer> leftOut) {
        return leftOut.isEmpty() ? null : MetroBundle.message("measurement.left-out",
                leftOut.entrySet().stream().sorted(Map.Entry.comparingByKey())
                        .map(reason -> ofLeftOut(reason.getKey(), NumberTexts.formatCount(reason.getValue())))
                        .collect(Collectors.joining(", ")));
    }

    private static @Nls String ofLeftOut(LeftOut why, String runs) {
        return switch (why) {
            case OTHER_VERSION -> MetroBundle.message("measurement.left-out.version", runs);
            case OTHER_EXCLUDED_CODE -> MetroBundle.message("measurement.left-out.excluded-code", runs);
            case OTHER_OPTIONS -> MetroBundle.message("measurement.left-out.options", runs);
            case OTHER_METRICS -> MetroBundle.message("measurement.left-out.metrics", runs);
            case UNREADABLE -> MetroBundle.message("measurement.left-out.unreadable", runs);
            case LATER -> MetroBundle.message("measurement.left-out.later", runs);
        };
    }
}
