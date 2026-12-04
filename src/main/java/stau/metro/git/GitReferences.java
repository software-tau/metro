package stau.metro.git;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// Which references to offer, and which one first.
final class GitReferences {

    // The usual names of the main line of development, local before remote
    private static final List<String> MAIN_LINE =
            List.of("main", "master", "origin/main", "origin/master", "develop", "origin/develop");

    private GitReferences() {
    }

    /// The default reference: the main branch, or the first branch that is not the current one when the repository
    /// has no branch with a usual name for it.
    static @Nullable String defaultReference(@NotNull Collection<String> names, @Nullable String currentBranch) {
        for (String candidate : MAIN_LINE) {
            if (names.contains(candidate)) {
                return candidate;
            }
        }
        for (String name : names) {
            if (!name.equals(currentBranch)) {
                return name;
            }
        }
        return names.isEmpty() ? null : names.iterator().next();
    }

    /// The names with the default one first and the rest by name, without repeats.
    static @NotNull List<String> defaultFirst(@NotNull Collection<String> names, @Nullable String currentBranch) {
        final String first = defaultReference(names, currentBranch);
        final Set<String> ordered = new LinkedHashSet<>();
        if (first != null) {
            ordered.add(first);
        }
        ordered.addAll(names.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList());
        return new ArrayList<>(ordered);
    }
}
