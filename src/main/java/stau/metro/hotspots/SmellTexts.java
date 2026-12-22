package stau.metro.hotspots;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/// Texts of the design smells, in the Summary and in the exports. Values and limits are formatted like the cells of the
/// results table.
public final class SmellTexts {

    @NonNls
    private static final String KEY_PREFIX = "smell.";

    private SmellTexts() {
    }

    /// "God Class", in the language of the plugin.
    public static @NotNull @Nls String name(@NotNull DesignSmell smell) {
        return MetroBundle.message(KEY_PREFIX + smell.id());
    }

    /// The English name whatever the language of the plugin, for the files that must not depend on it.
    public static @NotNull @NonNls String englishName(@NotNull DesignSmell smell) {
        return MetroBundle.english(KEY_PREFIX + smell.id());
    }

    /// "Feature Envy, Brain Method"; empty without smells.
    public static @NotNull @Nls String names(@NotNull List<DetectedSmell> smells) {
        return smells.stream().map(smell -> name(smell.smell())).collect(Collectors.joining(", "));
    }

    /// The cell of the row of a group: the smells of the element and how many its methods have, as in "God Class · in
    /// methods: 2"; for a class listed only for its methods, the second part alone. Empty when there are none.
    public static @NotNull @Nls String names(@NotNull HotSpotGroup group) {
        final String own = names(smellsOf(group));
        final int inMethods = countInMethods(group);
        if (inMethods == 0) {
            return own;
        }
        final String methods = MetroBundle.message("summary.smells.methods", NumberTexts.formatCount(inMethods));
        return own.isEmpty() ? methods : MetroBundle.message("summary.joined", own, methods);
    }

    /// "God Class: ATFD 12 > 5, WMC 61 ≥ 47, TCC 18.00% < 33.00%"
    public static @NotNull @Nls String explanation(@NotNull DetectedSmell smell) {
        return MetroBundle.message("smell.explanation", name(smell.smell()), smell.evidence().stream()
                .map(evidence -> evidence.condition().metric().getAbbreviation() + ' '
                        + HotSpotTexts.value(evidence.condition().metric(), evidence.value()) + ' '
                        + comparison(evidence.condition()))
                .collect(Collectors.joining(", ")));
    }

    /// A line for each smell, with the values that show it.
    public static @NotNull List<String> explanations(@NotNull List<DetectedSmell> smells) {
        return smells.stream().map(SmellTexts::explanation).toList();
    }

    /// The lines that explain the cell of the row of a group: those of the smells of the element and one that counts
    /// those of its methods by name, "In its methods: Feature Envy 2, Brain Method 1". Empty when there are none.
    public static @NotNull List<String> explanations(@NotNull HotSpotGroup group) {
        final List<String> lines = new ArrayList<>(explanations(smellsOf(group)));
        if (countInMethods(group) > 0) {
            lines.add(MetroBundle.message("smell.methods.explanation", count(group.methods()).entrySet().stream()
                    .map(entry -> name(entry.getKey()) + ' ' + NumberTexts.formatCount(entry.getValue()))
                    .collect(Collectors.joining(", "))));
        }
        return lines;
    }

    /// The rule of the smell: "Dispersed Coupling: CINT > 7, CDISP ≥ 50.00%, NBD > 1".
    public static @NotNull @Nls String rule(@NotNull DesignSmell smell) {
        return MetroBundle.message("smell.explanation", name(smell), smell.alternatives().stream()
                .map(alternative -> alternative.stream()
                        .map(condition -> condition.metric().getAbbreviation() + ' ' + comparison(condition))
                        .collect(Collectors.joining(", ")))
                .reduce((first, second) -> MetroBundle.message("smell.rule.or", first, second)).orElse(""));
    }

    /// How many of the hot spots have each smell, in the order of [DesignSmell]; without those that none has.
    public static @NotNull Map<DesignSmell, Integer> count(@NotNull Collection<HotSpot> hotSpots) {
        final Map<DesignSmell, Integer> counts = new EnumMap<>(DesignSmell.class);
        hotSpots.stream().flatMap(hotSpot -> hotSpot.smells().stream())
                .forEach(smell -> counts.merge(smell.smell(), 1, Integer::sum));
        return counts;
    }

    /// How many smells the row of a group has, those of its methods included.
    public static int count(@NotNull HotSpotGroup group) {
        return smellsOf(group).size() + countInMethods(group);
    }

    private static List<DetectedSmell> smellsOf(HotSpotGroup group) {
        return group.hotSpot() == null ? List.of() : group.hotSpot().smells();
    }

    private static int countInMethods(HotSpotGroup group) {
        return group.methods().stream().mapToInt(method -> method.smells().size()).sum();
    }

    // "≥ 47", "< 33.00%"
    private static String comparison(DesignSmell.Condition condition) {
        final Metric metric = condition.metric();
        return condition.comparison().operator() + ' ' + ThresholdTexts.formatLimit(metric, condition.limit());
    }
}
