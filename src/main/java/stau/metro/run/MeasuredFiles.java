package stau.metro.run;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The elements of a snapshot whose file a run of the files changed since a reference measured
/// ([MetricsRun#isPartial]), so that one the run does not have is gone rather than in a file it did not measure. A
/// snapshot does not keep the file of each element, so it is told by the classes and interfaces of the run: a method,
/// a class or an interface whose key starts with the key of one of them followed by `.` or `$`, before the parameters
/// of a method, is in the file of that class (`p.A.gone()`, `p.A.Inner`, `p.A$1`). A top-level class gone from a
/// changed file, and every element of a deleted file, are not told apart from those of a file not measured. A key
/// qualified with its origin ([RowKeys]) may be that of another element of the same name, so it is never matched by
/// its start; nor is a class or interface whose key is qualified in either run, as another class of the same name
/// (an `expect` and an `actual` class, one in the main and one in the test sources) may own the element.
///
/// Read in any thread, once made.
public final class MeasuredFiles {

    private final Map<MetricLevel, Set<String>> elements = new EnumMap<>(MetricLevel.class);
    private final Set<String> types = new HashSet<>();

    /// @param run      the run of changed files
    /// @param snapshot the run it is compared with, whose elements are asked about
    public MeasuredFiles(@NotNull MetricsRun run, @NotNull MetricsRun snapshot) {
        for (MetricLevel level : MetricLevel.values()) {
            if (!level.isAggregate()) {
                elements.put(level, Set.copyOf(Arrays.asList(run.getResults(level).getMeasuredObjects())));
            }
        }
        // the classes and interfaces with a plain key in both runs: one element of that name in each
        for (MetricLevel level : List.of(MetricLevel.CLASS, MetricLevel.INTERFACE)) {
            for (String type : snapshot.getResults(level).getMeasuredObjects()) {
                if (RowKeys.qualifierStart(type) == type.length() && elements.get(level).contains(type)) {
                    types.add(type);
                }
            }
        }
    }

    /// @return whether the run measured the element of the level or the file it is in; always for a package, a module,
    ///         a file type or the project, which the run has whatever files it measured ([MetricLevel#isAggregate])
    public boolean covers(@NotNull MetricLevel level, @NotNull String element) {
        if (level.isAggregate() || elements.get(level).contains(element)) {
            return true;
        }
        if (RowKeys.qualifierStart(element) < element.length()) {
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
