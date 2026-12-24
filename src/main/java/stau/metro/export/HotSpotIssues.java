package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetricNamesBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Severity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/// The hot spots of a run as issues, what the SARIF, the SonarQube and the GitLab Code Quality exports write: one issue
/// for each metric of each hot spot that goes beyond a threshold, worst first, at the place where the element is
/// declared, and one rule for each metric that has an issue. The texts are in English whatever the language of the
/// plugin, since the files are read by tools and shared with people who use other languages.
///
/// The acceptances of the project (the baseline, `.idea/stau-metro-baseline.xml`) are applied as the Summary applies
/// them ([HotSpotFinder]): a value they cover is left out, and a value worse than the one accepted is an issue. Every
/// format leaves the accepted values out: GitHub code scanning ignores the suppressions of a SARIF result and would
/// open an alert for each, and SonarQube and GitLab have no way to mark them.
///
/// A hot spot that the [SourceLocator] does not locate (a package, a module, a file type, the project, or an element
/// whose file is outside the project) has no issue: the formats place every issue in a file. It is counted in
/// [#unlocated()].
final class HotSpotIssues {

    /// The name of the tool, as the files give it.
    @NonNls
    static final String TOOL_NAME = "Stau Metro";
    /// The home of the tool, for the readers of a SARIF file.
    @NonNls
    static final String TOOL_URI = "https://github.com/software-tau/metro";

    /// One metric of one element beyond a threshold.
    record Issue(@NotNull MetricLevel level, @NotNull String element, @NotNull Crossing crossing,
                 @NotNull SourceLocation location) {

        @NotNull Metric metric() {
            return crossing.metric();
        }

        @NotNull Severity severity() {
            return crossing.severity();
        }

        /// What tells the issue from any other of the run and is the same from one run to the next: the metric, the
        /// level and the element (`method.cc|Method|p.C.m()`), not the lines nor the value. The element is the row of
        /// the results: it has its module in brackets while another module has an element of the same name.
        @NonNls @NotNull String identity() {
            return metric().getId() + "|" + level.exportName() + "|" + element;
        }
    }

    /// A metric that has issues: its stable id, English name and description, and the worst severity of its issues.
    record Rule(@NotNull Metric metric, @NonNls @NotNull String name, @NonNls @NotNull String abbreviation,
                @NonNls @NotNull String description, @NotNull Severity worst) {

        @NonNls @NotNull String id() {
            return metric.getId();
        }
    }

    private final List<Issue> issues;
    private final List<Rule> rules;
    private final int unlocated;
    private final Map<Metric, Integer> ruleIndex = new HashMap<>();

    private HotSpotIssues(List<Issue> issues, List<Rule> rules, int unlocated) {
        this.issues = issues;
        this.rules = rules;
        this.unlocated = unlocated;
        for (int i = 0; i < rules.size(); i++) {
            ruleIndex.put(rules.get(i).metric(), i);
        }
    }

    /// The issues of the hot spots of the run, judged with the thresholds of the profile, without the values that the
    /// acceptances of the project cover.
    static @NotNull HotSpotIssues of(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                     @NotNull Acceptances acceptances, @NotNull SourceLocator locator) {
        final List<Issue> issues = new ArrayList<>();
        final Map<Metric, Severity> worst = new LinkedHashMap<>();
        int unlocated = 0;
        for (HotSpot hotSpot : HotSpotFinder.find(run, null, profile, acceptances, false).hotSpots()) {
            final SourceLocation location = locator.locate(hotSpot.level(), hotSpot.element());
            if (location == null) {
                unlocated++;
                continue;
            }
            for (Crossing crossing : hotSpot.crossings()) {
                issues.add(new Issue(hotSpot.level(), hotSpot.element(), crossing, location));
                worst.merge(crossing.metric(), crossing.severity(),
                        (one, other) -> one.compareTo(other) >= 0 ? one : other);
            }
        }
        final List<Rule> rules = worst.entrySet().stream()
                .map(entry -> rule(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(Rule::id))
                .toList();
        return new HotSpotIssues(List.copyOf(issues), rules, unlocated);
    }

    /// Worst first: the order of the hot spots, and of the metrics of each.
    @NotNull List<Issue> issues() {
        return issues;
    }

    /// By id.
    @NotNull List<Rule> rules() {
        return rules;
    }

    /// The hot spots left out because they have no place in a file; one whose every value is accepted is not counted.
    int unlocated() {
        return unlocated;
    }

    private static Rule rule(Metric metric, Severity worst) {
        final String name = englishName(metric);
        return new Rule(metric, name, englishAbbreviation(metric), englishDescription(metric, name), worst);
    }

    /// The English name of the metric; its display name for a metric the plugin has no texts of.
    static @NonNls @NotNull String englishName(@NotNull Metric metric) {
        final String name = MetricNamesBundle.english(metric.getId() + ".name");
        return name != null ? name : metric.getDisplayName();
    }

    /// The English abbreviation of the metric; its own for a metric the plugin has no texts of.
    static @NonNls @NotNull String englishAbbreviation(@NotNull Metric metric) {
        final String abbreviation = MetricNamesBundle.english(metric.getId() + ".abbreviation");
        return abbreviation != null ? abbreviation : metric.getAbbreviation();
    }

    // The one-line summary of the concept of the metric, as plain text; the name for a metric outside the catalog
    private static String englishDescription(Metric metric, String name) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
        final String summary = concept == null ? null
                : MetricHelpBundle.find(concept.textKey("summary"), Locale.ENGLISH);
        return summary == null || summary.isBlank() ? name : plainText(summary);
    }

    // The help texts may have HTML: <code>open</code>, &amp;
    static @NonNls @NotNull String plainText(@NotNull String html) {
        return StringUtil.unescapeXmlEntities(StringUtil.removeHtmlTags(html, false)).trim();
    }

    /// What the issue says, in English: "p.C.m(): Cyclomatic Complexity (v(G)) is 25, above the error threshold of
    /// 20." The numbers are for people ([#value], [#limit]): the formats that have a field for the exact value write it
    /// apart.
    static @NonNls @NotNull String message(@NotNull Issue issue, @NotNull Rule rule) {
        final Crossing crossing = issue.crossing();
        return issue.element() + ": " + rule.name() + " (" + rule.abbreviation() + ") is " + value(crossing) + ", "
                + (crossing.limit().side() == Side.ABOVE ? "above" : "below")
                + " the " + (crossing.severity() == Severity.ERROR ? "error" : "warning") + " threshold of "
                + limit(crossing) + ".";
    }

    /// The value of the crossing for people to read, whatever the locale, as the results table shows it: with two
    /// decimals at most, unless it takes more to tell it from the threshold ([ExportNumbers#beyond]), a ratio as a
    /// percentage, and the value at which the metric saturates ([Metric#getSaturation]) as more than it.
    static @NonNls @NotNull String value(@NotNull Crossing crossing) {
        final double value = crossing.value();
        final Double saturation = crossing.metric().getSaturation();
        return saturation != null && Double.isFinite(value) && value >= saturation
                ? "more than " + ExportNumbers.decimal(saturation)
                : ExportNumbers.beyond(value, crossing.limit().value(), isRatio(crossing));
    }

    /// The threshold the crossing goes beyond, for people to read: with its decimals, and a ratio as a percentage.
    static @NonNls @NotNull String limit(@NotNull Crossing crossing) {
        return ExportNumbers.limit(crossing.limit().value(), isRatio(crossing));
    }

    private static boolean isRatio(Crossing crossing) {
        return crossing.metric().getAggregation() == Aggregation.RATIO;
    }

    /// The SHA-256, in 64 hexadecimal digits, of an [Issue#identity], alone or after what a format puts before it. The
    /// fingerprints of the formats are made from it and never change once released: the readers would take every issue
    /// for a new one.
    static @NonNls @NotNull String hash(@NotNull String identity) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is in every Java platform", e);
        }
    }

    /// The rule of the metric of the issue.
    @NotNull Rule ruleOf(@NotNull Issue issue) {
        return rules.get(ruleIndexOf(issue));
    }

    /// The position of the rule of the issue among the rules.
    int ruleIndexOf(@NotNull Issue issue) {
        final Integer index = ruleIndex.get(issue.metric());
        if (index == null) {
            throw new IllegalArgumentException("No rule for " + issue.metric().getId());
        }
        return index;
    }
}
