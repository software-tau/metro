package stau.metro.help;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.profile.MetricsProfileRepository;

import java.util.stream.Stream;

/// The links from a help text to the help of another metric, which name it by its id:
/// `<a href="metric:class.dependencies">Dependencies</a>`.
///
/// The help of a concept is written once for the metrics of all its levels, and a link of it names the metric of one of
/// them. In the help of a metric of another level it goes to the metric of that level ([#idAtLevel]). A sentence that
/// is about one level whatever the metric shown, such as "To judge whether a method is too long, use", ends the target
/// of its link with `!` to keep the metric it names: `metric:method.ncloc!`.
public final class MetricLinks {

    @NonNls
    public static final String SCHEME = "metric";
    @NonNls
    private static final String PREFIX = SCHEME + ":";
    @NonNls
    private static final String KEEPS_LEVEL = "!";
    // What the catalog adds to the id of a concept in that of the same measure for the levels above a class
    @NonNls
    private static final String LEVELS_ABOVE = "-aggregate";

    private MetricLinks() {
    }

    /// The id of the metric that the target of a link names (`class.dependencies` for `metric:class.dependencies`),
    /// or `null` if it is not a link to a metric.
    public static @Nullable @NonNls String metricId(@NotNull @NonNls String href) {
        if (!href.startsWith(PREFIX)) {
            return null;
        }
        final int end = keepsLevel(href) ? href.length() - KEEPS_LEVEL.length() : href.length();
        final String id = href.substring(PREFIX.length(), end);
        return id.isEmpty() ? null : id;
    }

    /// Whether the link goes to the metric it names from the help of every level.
    public static boolean keepsLevel(@NotNull @NonNls String href) {
        return href.startsWith(PREFIX) && href.endsWith(KEEPS_LEVEL);
    }

    /// The target of a link to the metric.
    static @NotNull @NonNls String href(@NotNull Metric metric) {
        return PREFIX + metric.getId();
    }

    /// The metric that the target of a link names; `null` if it is not a link to a metric, or the metric is not
    /// registered now, as a Kotlin metric while the Kotlin plugin is disabled.
    public static @Nullable Metric target(@NotNull @NonNls String href) {
        final String id = metricId(href);
        return id == null ? null : MetricsProfileRepository.getInstance().getMetric(id);
    }

    /// The metric that a link written in a text of the concept goes to from the help of a metric of the concept: the
    /// one of the same level ([#idAtLevel]), or the one it names if it keeps its level or there is none registered
    /// there.
    ///
    /// @return `null` as [#target(String)]
    static @Nullable Metric target(@NotNull @NonNls String href, @NotNull Metric shown,
                                   @NotNull MetricConcept concept) {
        final String id = metricId(href);
        if (id == null) {
            return null;
        }
        final Metric atLevel = keepsLevel(href) ? null
                : MetricsProfileRepository.getInstance().getMetric(idAtLevel(id, shown.getId(), concept));
        return atLevel != null ? atLevel : target(href);
    }

    /// The id of the metric of the level of `shownId` that measures the same as the metric `id`:
    /// `project.loc-test` for `package.loc-test` in the help of `project.test-ratio`.
    ///
    /// The catalog has the lines of code in two concepts, as those of a method are to be judged and those of a package
    /// are not: `lines-of-code`, and `lines-of-code-aggregate` for the levels above a class. A link to the first goes
    /// to the second in the help of one of those levels: to `project.loc` for `method.loc` in that of `project.cloc`.
    ///
    /// The same `id` if there is no metric of that level. Also if the concept that links to it has no metric of the
    /// level of `id`: then the text is not about the level shown, as that of the maximum operation size of a class,
    /// which speaks of the statements of one method.
    ///
    /// @param concept the concept whose text has the link
    public static @NotNull @NonNls String idAtLevel(@NotNull @NonNls String id, @NotNull @NonNls String shownId,
                                                    @NotNull MetricConcept concept) {
        final MetricCatalog catalog = MetricCatalog.getInstance();
        final MetricConcept linked = catalog.conceptFor(id);
        if (linked == null || concept.metricIds().stream().noneMatch(each -> levelOf(each).equals(levelOf(id)))) {
            return id;
        }
        final String levelsAbove = linked.id() + LEVELS_ABOVE;
        return Stream.concat(Stream.of(linked),
                        catalog.concepts().stream().filter(each -> each.id().equals(levelsAbove)))
                .flatMap(each -> each.metricIds().stream())
                .filter(each -> levelOf(each).equals(levelOf(shownId)))
                .findFirst().orElse(id);
    }

    /// What the id of a metric begins with, which says its level and tells the metrics of a package that include its
    /// subpackages: `package-recursive` for `package-recursive.loc`. A concept has one metric at most for each.
    private static String levelOf(String id) {
        final int dot = id.indexOf('.');
        return dot < 0 ? id : id.substring(0, dot);
    }
}
