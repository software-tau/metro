package stau.metro.run;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The elements of a run whose file another run, of the files changed since a reference ([MetricsRun#isPartial]),
/// measured. It serves either way round: for a partial run compared with a snapshot, an element of the snapshot that
/// the run does not have is gone only if the run measured its file; for a run compared with a partial snapshot, an
/// element of the run that the snapshot does not have is new only if the snapshot measured its file, and is not
/// compared otherwise.
///
/// A run does not keep the file of each element, so it is told by the classes and interfaces of both runs: a method,
/// a class or an interface whose key starts with the key of one of them followed by `.` or `$`, before the parameters
/// of a method, is in the file of that class (`p.A.gone()`, `p.A.Inner`, `p.A$1`). A top-level class gone from a
/// changed file, or added to one, and every element of a deleted or added file, are not told apart from those of a
/// file not measured. A key qualified with its origin ([RowKeys]) may be that of another element of the same name, so
/// it is never matched by its start; nor is a class or interface whose key is qualified in either run, as another
/// class of the same name (an `expect` and an `actual` class, one in the main and one in the test sources) may own the
/// element.
///
/// Read in any thread, once made.
public final class MeasuredFiles {

    private final Map<MetricLevel, Set<String>> elements = new EnumMap<>(MetricLevel.class);
    private final Set<String> types = new HashSet<>();

    /// @param partial the run of changed files: a partial run, or a partial snapshot
    /// @param other   the run it is compared with, whose elements are asked about
    public MeasuredFiles(@NotNull MetricsRun partial, @NotNull MetricsRun other) {
        for (MetricLevel level : MetricLevel.values()) {
            elements.put(level, Set.copyOf(Arrays.asList(partial.getResults(level).getMeasuredObjects())));
        }
        // the classes and interfaces with a plain key in both runs: one element of that name in each
        for (MetricLevel level : List.of(MetricLevel.CLASS, MetricLevel.INTERFACE)) {
            for (String type : other.getResults(level).getMeasuredObjects()) {
                if (RowKeys.qualifierStart(type) == type.length() && elements.get(level).contains(type)) {
                    types.add(type);
                }
            }
        }
    }

    /// @return whether the partial run measured the element of the level or the file it is in; always for a package,
    ///         a module, a file type or the project, which the partial run has whatever files it measured
    ///         ([MetricLevel#isAggregate]). No caller asks about those now: a comparison where either run is partial
    ///         compares no aggregate, in the tables, the Summary and the CI command, so they never get here
    public boolean covers(@NotNull MetricLevel level, @NotNull String element) {
        return level.isAggregate() || measuredFileOf(level, element);
    }

    /// @return whether the partial run measured the element of the level or the file it is in, as [#covers] says,
    ///         except that a package, a module, a file type or the project counts only if the partial run has it:
    ///         one it does not have is one of whose files it measured none. As with [#covers], no caller asks about
    ///         an aggregate now
    public boolean measuredFileOf(@NotNull MetricLevel level, @NotNull String element) {
        if (elements.get(level).contains(element)) {
            return true;
        }
        if (level.isAggregate() || RowKeys.qualifierStart(element) < element.length()) {
            return false;
        }
        final int parameters = element.indexOf('(');
        final int end = parameters < 0 ? element.length() : parameters;
        for (int i = 0; i < end; i++) {
            final char c = element.charAt(i);
            if ((c == '.' || c == '$') && types.contains(element.substring(0, i))) {
                return true;
            }
        }
        return false;
    }
}
