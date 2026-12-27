package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.run.ElementPlace;
import stau.metro.run.ElementPlaces;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Puts the hot spots of the Summary under their package and, when the run measured several modules, the packages under
/// their module, by where the run read each element ([ElementPlaces]).
///
/// The project, the file types and the elements of which the run does not know where they are stay on their own. So does
/// a module that is a hot spot when there are no rows of modules. A package that is a hot spot is the row of its
/// section; one that spans several modules, whose values are of all of them, has a row of its own, as it is in none.
public final class HotSpotSections {

    // A section while it is being filled
    private static final class Builder {
        private final MetricLevel level;
        private final String element;
        private HotSpot hotSpot;
        private List<String> modules = List.of();
        // What is inside, in the order of the first hot spot of each one
        private final List<Object> entries = new ArrayList<>();
        private final Map<String, Builder> packages = new LinkedHashMap<>();
        // The hot spots inside, without the element itself
        private int count = 0;

        private Builder(MetricLevel level, String element) {
            this.level = level;
            this.element = element;
        }

        private Builder packageNamed(String name) {
            return packages.computeIfAbsent(name, missing -> {
                final Builder builder = new Builder(MetricLevel.PACKAGE, name);
                entries.add(builder);
                return builder;
            });
        }
    }

    private final ElementPlaces places;
    private final Builder root = new Builder(MetricLevel.PROJECT, "");
    private final Map<String, Builder> modules = new HashMap<>();

    private HotSpotSections(ElementPlaces places) {
        this.places = places;
    }

    /// @param shown the hot spots to show, in the order of the worst of each group, as [HotSpotGroups#group] gives them
    /// @param all   those of `shown` and the ones that the filters or the chosen category hide, to say how many of each
    ///              section they hide
    public static @NotNull List<HotSpotEntry> of(@NotNull List<HotSpotGroup> shown, @NotNull List<HotSpotGroup> all,
                                                 @NotNull ElementPlaces places) {
        final HotSpotSections sections = new HotSpotSections(places);
        shown.forEach(sections::add);
        final HotSpotSections whole = new HotSpotSections(places);
        all.forEach(whole::add);
        return entriesOf(sections.root, whole.root, whole.modules);
    }

    private void add(HotSpotGroup group) {
        switch (group.level()) {
            case PROJECT, FILE_TYPE -> root.entries.add(group);
            case MODULE -> {
                if (places.hasSeveralModules()) {
                    module(group.element()).hotSpot = group.hotSpot();
                } else {
                    root.entries.add(group);
                }
            }
            case PACKAGE -> addPackage(group);
            case CLASS, INTERFACE, METHOD -> addDeclared(group);
        }
    }

    private void addPackage(HotSpotGroup group) {
        final List<String> modulesOfIt = places.hasSeveralModules() ? places.modulesOf(group.element()) : List.of();
        final Builder of = modulesOfIt.size() == 1 ? module(modulesOfIt.get(0)) : root;
        of.count++;
        final Builder ofPackage = of.packageNamed(group.element());
        ofPackage.hotSpot = group.hotSpot();
        ofPackage.modules = modulesOfIt.size() > 1 ? modulesOfIt : List.of();
    }

    private void addDeclared(HotSpotGroup group) {
        final ElementPlace place = placeOf(group);
        if (place == null) {
            root.entries.add(group);
            return;
        }
        final Builder module = places.hasSeveralModules() && place.module() != null ? module(place.module()) : null;
        final Builder ofPackage = (module == null ? root : module).packageNamed(place.packageName());
        ofPackage.entries.add(group);
        final int count = group.methods().size() + (group.hotSpot() == null ? 0 : 1);
        ofPackage.count += count;
        if (module != null) {
            module.count += count;
        }
    }

    // Of a class that the run did not record, where its methods are: they are in it
    private @Nullable ElementPlace placeOf(HotSpotGroup group) {
        final ElementPlace own = places.placeOf(group.level(), group.element());
        return own != null || group.methods().isEmpty() ? own
                : places.placeOf(MetricLevel.METHOD, group.methods().get(0).element());
    }

    private Builder module(String name) {
        return modules.computeIfAbsent(name, missing -> {
            final Builder builder = new Builder(MetricLevel.MODULE, name);
            root.entries.add(builder);
            return builder;
        });
    }

    private static List<HotSpotEntry> entriesOf(Builder shown, Builder whole, Map<String, Builder> wholeModules) {
        final List<HotSpotEntry> entries = new ArrayList<>(shown.entries.size());
        for (Object entry : shown.entries) {
            if (entry instanceof Builder section) {
                final Builder all = section.level == MetricLevel.MODULE ? wholeModules.get(section.element)
                        : whole.packages.get(section.element);
                entries.add(new HotSpotSection(section.level, section.element, section.hotSpot,
                        entriesOf(section, all, wholeModules), all.count - section.count, section.modules));
            } else {
                entries.add((HotSpotGroup) entry);
            }
        }
        return List.copyOf(entries);
    }
}
