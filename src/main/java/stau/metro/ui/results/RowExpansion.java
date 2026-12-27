package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/// Which rows of the Summary show what they have inside. At first the classes are closed, so that the list is one of
/// classes, and the packages and the modules are open, so that grouping hides nothing.
///
/// A filter opens what would hide what it finds, and the rows go back to how the user left them once it ends: what is
/// opened or closed while it is on is of the filter alone.
final class RowExpansion {

    /// What the rows open for, besides what the user chose.
    enum Opening {
        /// Nothing: as the user left them.
        AS_LEFT,
        /// The classes that are there only for the methods that a filter found.
        FOUND,
        /// Every row, for a list so short that nothing of it should be folded.
        ALL
    }

    // The keys of the classes, also those that are not in the rows any more
    private final Set<String> openClasses;
    private final Set<String> closedSections;
    private final Map<String, Boolean> whileFiltered = new HashMap<>();
    private Opening opening = Opening.AS_LEFT;

    RowExpansion(@NotNull Set<String> openClasses) {
        this(openClasses, Set.of());
    }

    private RowExpansion(Set<String> openClasses, Set<String> closedSections) {
        this.openClasses = new HashSet<>(openClasses);
        this.closedSections = new HashSet<>(closedSections);
    }

    void setOpening(@NotNull Opening opening) {
        if (opening == Opening.AS_LEFT) {
            whileFiltered.clear();
        }
        this.opening = opening;
    }

    /// @param section    whether the row is of a package or a module
    /// @param onlyInside whether the row is not a hot spot itself, and is there only for what it has inside
    boolean isOpen(@NotNull String key, boolean section, boolean onlyInside) {
        if (opening == Opening.AS_LEFT) {
            return section ? !closedSections.contains(key) : openClasses.contains(key);
        }
        final Boolean chosen = whileFiltered.get(key);
        return chosen != null ? chosen
                : section || opening == Opening.ALL || onlyInside || openClasses.contains(key);
    }

    void setOpen(@NotNull String key, boolean section, boolean open) {
        if (opening != Opening.AS_LEFT) {
            whileFiltered.put(key, open);
        } else if (section) {
            change(closedSections, key, !open);
        } else {
            change(openClasses, key, open);
        }
    }

    private static void change(Set<String> keys, String key, boolean add) {
        if (add) {
            keys.add(key);
        } else {
            keys.remove(key);
        }
    }

    /// @return the keys of the classes that the user opened, a copy
    @NotNull Set<String> openClasses() {
        return Set.copyOf(openClasses);
    }
}
