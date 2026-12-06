package stau.metro.export;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/// The hot spots of a run as issues, what the SARIF and the SonarQube exports write: one issue for each metric of each
/// hot spot that goes beyond a threshold, worst first, at the place where the element is declared, and one rule for
/// each metric that has an issue. The texts are in English whatever the language of the plugin, since the files are
/// read by tools and shared with people who use other languages.
///
/// The acceptances of the project (the baseline, `.idea/stau-metro-baseline.xml`) are applied as the Summary applies
/// them ([HotSpotFinder]): a value they cover is accepted, and a value worse than the one accepted is not. The accepted
/// values are either left out or kept and marked ([Issue#acceptance()]), as the format asks.
///
/// A hot spot that the [SourceLocator] does not locate (a package, a module, a file type, the project, or an element
/// whose file is outside the project) has no issue: both formats place every issue in a file. It is counted in
/// [#unlocated()], unless every value of it is accepted.
final class HotSpotIssues {

    /// The name of the tool, as the files give it.
    @NonNls
    static final String TOOL_NAME = "Stau Metro";
    /// The home of the tool, for the readers of a SARIF file.
    @NonNls
    static final String TOOL_URI = "https://github.com/software-tau/metro";

    /// One metric of one element beyond a threshold.
    ///
    /// @param acceptance the acceptance that covers the value, when the issues keep the accepted values; `null` for a
    ///                   value that is not accepted, or that is worse than the value accepted
    record Issue(@NotNull MetricLevel level, @NotNull String element, @NotNull Crossing crossing,
                 @NotNull SourceLocation location, @Nullable Acceptance acceptance) {

        /// Whether an acceptance of the project covers the value.
        boolean isAccepted() {
            return acceptance != null;
        }

        @NotNull Metric metric() {
            return crossing.metric();
        }

        @NotNull Severity severity() {
            return crossing.severity();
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

    /// The issues of the hot spots of the run, judged with the thresholds of the profile and the acceptances of the
    /// project.
    ///
    /// @param keepAccepted whether the values the acceptances cover are issues too, marked with their acceptance
    ///                     (SARIF suppresses them), or are left out (SonarQube)
    static @NotNull HotSpotIssues of(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                     @NotNull Acceptances acceptances, boolean keepAccepted,
                                     @NotNull SourceLocator locator) {
        final List<Issue> issues = new ArrayList<>();
        final Map<Metric, Severity> worst = new LinkedHashMap<>();
        int unlocated = 0;
        for (HotSpot hotSpot : HotSpotFinder.find(run, null, profile, acceptances, keepAccepted).hotSpots()) {
            final SourceLocation location = locator.locate(hotSpot.level(), hotSpot.element());
            if (location == null) {
                if (!hotSpot.isAccepted()) {
                    unlocated++;
                }
                continue;
            }
            for (Crossing crossing : hotSpot.crossings()) {
                final Acceptance acceptance = hotSpot.isAccepted(crossing) ? hotSpot.acceptanceOf(crossing) : null;
                issues.add(new Issue(hotSpot.level(), hotSpot.element(), crossing, location, acceptance));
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

    /// The hot spots left out because they have no place in a file, but for those whose every value is accepted.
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

    private static String englishAbbreviation(Metric metric) {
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
    /// 20." The numbers do not depend on the locale; a ratio is a percentage, as the results table shows it.
    static @NonNls @NotNull String message(@NotNull Issue issue, @NotNull Rule rule) {
        final Crossing crossing = issue.crossing();
        final boolean ratio = crossing.metric().getAggregation() == Aggregation.RATIO;
        return issue.element() + ": " + rule.name() + " (" + rule.abbreviation() + ") is "
                + (ratio ? ExportNumbers.percent(crossing.value())
                : ExportNumbers.value(crossing.metric(), crossing.value())) + ", "
                + (crossing.limit().side() == Side.ABOVE ? "above" : "below")
                + " the " + (crossing.severity() == Severity.ERROR ? "error" : "warning") + " threshold of "
                + (ratio ? ExportNumbers.percent(crossing.limit().value())
                : ExportNumbers.decimal(crossing.limit().value())) + ".";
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
