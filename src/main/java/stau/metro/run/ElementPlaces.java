package stau.metro.run;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// Where the elements of a run are: the module and the package of each class, interface and method
/// ([ElementPlace]), and the modules of each package. It reads only what the run recorded, no PSI, so it can be made and
/// asked in any thread once the run has ended.
public final class ElementPlaces {

    // Before NONE, which reads it
    private static final List<MetricLevel> LEVELS =
            List.of(MetricLevel.CLASS, MetricLevel.INTERFACE, MetricLevel.METHOD);

    /// Those of results of which it is not known where their elements are, as a snapshot read from a file.
    public static final ElementPlaces NONE = new ElementPlaces(new MetricsRun());

    private final MetricsRun run;
    private final Set<String> modules = new TreeSet<>();
    // The modules with elements declared in each package, not in those under it
    private final Map<String, Set<String>> modulesByPackage = new HashMap<>();

    private ElementPlaces(@NotNull MetricsRun run) {
        this.run = run;
        for (MetricLevel level : LEVELS) {
            for (ElementPlace place : run.getResults(level).getPlaces()) {
                if (place.module() != null) {
                    modules.add(place.module());
                    modulesByPackage.computeIfAbsent(place.packageName(), name -> new TreeSet<>())
                            .add(place.module());
                }
            }
        }
    }

    /// @param run one that has ended, which nobody writes any more
    public static @NotNull ElementPlaces of(@NotNull MetricsRun run) {
        return new ElementPlaces(run);
    }

    /// @return where the class, interface or method is declared; `null` for an element of another level, and when the run
    ///         does not know it
    public @Nullable ElementPlace placeOf(@NotNull MetricLevel level, @NotNull String element) {
        return LEVELS.contains(level) ? run.getResults(level).getPlaceForMeasuredObject(element) : null;
    }

    /// @return whether the run measured elements of two modules or more
    public boolean hasSeveralModules() {
        return modules.size() > 1;
    }

    /// @return the modules that declare something in the package or, for one with nothing of its own, in those under it,
    ///         by name; empty when the run measured nothing there
    public @NotNull List<String> modulesOf(@NotNull String packageName) {
        final Set<String> own = modulesByPackage.get(packageName);
        if (own != null) {
            return List.copyOf(own);
        }
        final String prefix = packageName.isEmpty() ? "" : packageName + '.';
        return modulesByPackage.entrySet().stream().filter(entry -> entry.getKey().startsWith(prefix))
                .map(Map.Entry::getValue).flatMap(Collection::stream).distinct().sorted().toList();
    }
}
