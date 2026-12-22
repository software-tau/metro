package stau.metro.run;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/// The keys of rows whose elements share a name. When elements of different origins ([RowOrigin]) are recorded under
/// the same key, each row gets that key followed by a qualifier in brackets, `com.acme.Util [app]`: the module of
/// the element when that tells it apart from the others with the key, the module and the source root when not
/// (`com.acme.Util [app, src/test/java]`), and the file too as a last resort. The rows without a clash keep their
/// plain key, so that a snapshot taken before still matches them.
///
/// A plain key never ends in `]` after a ` [` (a class name, a method signature, a Kotlin key), so a qualified key
/// can be told from a plain one and taken apart without knowing its origin.
public final class RowKeys {

    private static final String OPEN = " [";
    private static final String SEPARATOR = ", ";

    private RowKeys() {
    }

    /// @return the key followed by the qualifier in brackets
    public static @NotNull String qualified(@NotNull String key, @NotNull String qualifier) {
        return key + OPEN + qualifier + ']';
    }

    /// @return where the qualifier of a qualified key starts (its space), or the length of the key if it has none
    public static int qualifierStart(@NotNull String key) {
        if (!key.endsWith("]")) {
            return key.length();
        }
        final int open = key.lastIndexOf(OPEN);
        return open < 0 ? key.length() : open;
    }

    /// @return the key without its qualifier
    public static @NotNull String plain(@NotNull String key) {
        return key.substring(0, qualifierStart(key));
    }

    /// @return the qualifier of the key with its space and brackets (` [app]`), or `""` if it has none
    public static @NotNull String qualifierOf(@NotNull String key) {
        return key.substring(qualifierStart(key));
    }

    /// The qualifier of each origin among others that share a key: the shortest one that tells it apart, as the
    /// class says.
    ///
    /// @param origins different origins
    /// @return the qualifier of each origin, in the order given, all different
    public static @NotNull Map<RowOrigin, String> qualifiers(@NotNull Collection<RowOrigin> origins) {
        final Map<RowOrigin, String> qualifiers = new LinkedHashMap<>();
        for (RowOrigin origin : origins) {
            qualifiers.put(origin, qualifier(origin, origins));
        }
        if (new HashSet<>(qualifiers.values()).size() < qualifiers.size()) {
            // a module named like a module and a source root: the whole origin tells them apart
            qualifiers.replaceAll((origin, qualifier) -> join(origin.module(), origin.sourceRoot(), origin.path()));
        }
        return qualifiers;
    }

    /// The qualifiers that an origin can get among others ([#qualifiers]), the shortest first: which one depends on the
    /// others, so a run that measured only some of the elements cannot tell the one that a run of all of them gives.
    static @NotNull List<String> possibleQualifiers(@NotNull RowOrigin origin) {
        return Stream.of(join(origin.module()), join(origin.module(), origin.sourceRoot()),
                        join(origin.module(), origin.sourceRoot(), origin.path()))
                .filter(qualifier -> !qualifier.isEmpty()).distinct().toList();
    }

    /// Every key that the row of an element can have in some run, given its plain key and where it is declared: the
    /// plain one first, then the one with each qualifier that the origin can get. An acceptance under any of them is
    /// of that element, as far as its file alone can tell.
    ///
    /// @param origin `null` if not known: only the plain key
    public static @NotNull List<String> possibleKeys(@NotNull String plain, @Nullable RowOrigin origin) {
        final List<String> keys = new ArrayList<>();
        keys.add(plain);
        if (origin != null) {
            for (String qualifier : possibleQualifiers(origin)) {
                keys.add(qualified(plain, qualifier));
            }
        }
        return keys;
    }

    private static String qualifier(RowOrigin origin, Collection<RowOrigin> origins) {
        final Set<String> modules = new HashSet<>();
        final Set<List<String>> roots = new HashSet<>();
        for (RowOrigin other : origins) {
            if (!other.equals(origin)) {
                modules.add(other.module());
                roots.add(rootOf(other));
            }
        }
        if (origin.module() != null && !modules.contains(origin.module())) {
            return origin.module();
        }
        if (origin.sourceRoot() != null && !roots.contains(rootOf(origin))) {
            return join(origin.module(), origin.sourceRoot());
        }
        return join(origin.module(), origin.sourceRoot(), origin.path());
    }

    private static List<String> rootOf(RowOrigin origin) {
        final List<String> root = new ArrayList<>(2);
        root.add(origin.module());
        root.add(origin.sourceRoot());
        return root;
    }

    private static String join(String... parts) {
        final List<String> present = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (part != null) {
                present.add(part);
            }
        }
        return String.join(SEPARATOR, present);
    }
}
