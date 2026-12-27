package stau.metro.changes;

import com.intellij.openapi.progress.ProgressManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/// Finds which element of the code before the changes each element after them was, so that what only moved or got another
/// name is not taken for new. Each one is at most one of the other side. In this order:
///
/// 1. the one with the same key in the same file, the class of the same Kotlin file, whose name is that of the file,
///    and then the one with the same key in any of the changed files;
/// 2. a class, the one that looks most like it among those left ([#ALIKE]), as it was renamed or is in another package;
/// 3. a method of a class found so, or of the same file, the one with the same name and parameters there, and then the
///    only one left with its name, whose parameters changed;
/// 4. a method, the one left that looks most like it.
///
/// Whatever is left is new, in doubt too: two short methods that look alike say nothing ([#ENOUGH]).
final class ElementMatcher {

    /// How much of the text two elements have to share to be the same one with another name.
    static final double ALIKE = 0.6;
    /// How much of the text of an element has to come from another one to have been taken out of it.
    static final double TAKEN_OUT = 0.8;
    /// How many pieces the text needs for the likeness to mean something.
    static final int ENOUGH = 12;

    // the constructors, which change their name with that of their class
    private static final String CONSTRUCTOR = "(new)";

    private final List<Version> before;
    private final List<Version> after;
    // by the one after
    private final Map<Version, Version> found = new IdentityHashMap<>();
    // by the one before
    private final Map<Version, Version> became = new IdentityHashMap<>();
    // the types after by their element, for the methods inside them
    private final Map<MeasuredElement, Version> typesAfter = new IdentityHashMap<>();
    private final Map<MeasuredElement, Version> typesBefore = new IdentityHashMap<>();

    ElementMatcher(@NotNull List<Version> before, @NotNull List<Version> after) {
        this.before = before;
        this.after = after;
        after.stream().filter(each -> !each.isMethod()).forEach(each -> typesAfter.put(each.element(), each));
        before.stream().filter(each -> !each.isMethod()).forEach(each -> typesBefore.put(each.element(), each));
        pair(each -> new InFile(each.file(), each.element().level().name() + each.element().key()), false);
        pair(each -> each.element().ofFile() ? each.file() : null, true);
        pair(each -> each.element().level().name() + each.element().key(), true);
        pairAlike(each -> !each.isMethod());
        pairMembers(MeasuredElement::name);
        pairMembers(ElementMatcher::nameWithoutParameters);
        pairAlike(Version::isMethod);
    }

    private record InFile(int file, String key) {
    }

    private record InOwner(Object owner, String name) {
    }

    private record Candidate(Version before, Version after, double likeness) {
    }

    /// The element before the changes, or `null` if there was none.
    @Nullable Version before(@NotNull Version one) {
        return found.get(one);
    }

    /// Whether the value of a new element comes with code taken out of an element that had one at least as bad, as when
    /// a long method is split: the new one is not a new problem but a part of the one there was. A copy of code that
    /// is still where it was is not taken out of there.
    boolean isTakenOut(@NotNull Version one, @NotNull LiveValue value) {
        if (value.assessment().crossed() == null) {
            return false;
        }
        for (final Version each : before) {
            final LiveValue had = each.isMethod() == one.isMethod() ? each.valueOf(value) : null;
            if (had != null && !value.assessment().crossed().side().isCrossedBy(value.value(), had.value())
                    && shared(one.pieces(), goneFrom(each)) >= TAKEN_OUT * one.pieces().size()) {
                return true;
            }
        }
        return false;
    }

    // What the text of an element no longer has after the changes
    private Set<Integer> goneFrom(Version one) {
        final Version now = became.get(one);
        if (now == null) {
            return one.pieces();
        }
        final Set<Integer> gone = new HashSet<>(one.pieces());
        gone.removeAll(now.pieces());
        return gone;
    }

    // The elements left with the same name in the sense given: the first with the first and so on, or only when there is
    // one on each side
    private void pair(Function<Version, Object> name, boolean onlyOne) {
        final Map<Object, List<Version>> left = byName(before, name, became);
        byName(after, name, found).forEach((each, now) -> {
            final List<Version> was = left.getOrDefault(each, List.of());
            if (onlyOne && (was.size() != 1 || now.size() != 1)) {
                return;
            }
            for (int i = 0; i < Math.min(was.size(), now.size()); i++) {
                join(was.get(i), now.get(i));
            }
        });
    }

    private static Map<Object, List<Version>> byName(List<Version> versions, Function<Version, Object> name,
                                                     Map<Version, Version> done) {
        final Map<Object, List<Version>> named = new LinkedHashMap<>();
        for (final Version each : versions) {
            final Object key = done.containsKey(each) ? null : name.apply(each);
            if (key != null) {
                named.computeIfAbsent(key, any -> new ArrayList<>()).add(each);
            }
        }
        return named;
    }

    private void join(Version was, Version now) {
        found.put(now, was);
        became.put(was, now);
    }

    // The methods of the classes that are the same one, or of no class in the same file, with the same name
    private void pairMembers(Function<MeasuredElement, String> nameOf) {
        pair(each -> {
            final Object owner = each.isMethod() ? ownerOf(each) : null;
            return owner == null ? null : new InOwner(owner, nameOf.apply(each.element()));
        }, true);
    }

    // The class before the changes that the method was in or is in now, or the number of the file for one that is in no
    // class; null for a method of a new class
    private @Nullable Object ownerOf(Version method) {
        final MeasuredElement owner = method.element().owner();
        if (owner == null) {
            return method.file();
        }
        final Version was = typesBefore.get(owner);
        if (was != null) {
            return was;
        }
        final Version now = typesAfter.get(owner);
        return now == null ? null : found.get(now);
    }

    private static String nameWithoutParameters(MeasuredElement method) {
        final String name = method.shortName();
        return method.owner() != null && name.equals(method.owner().name()) ? CONSTRUCTOR : name;
    }

    // Each of the elements left with the one that looks most like it, the most alike first
    private void pairAlike(Predicate<Version> which) {
        final List<Version> was = left(before, which, became);
        final List<Version> now = left(after, which, found);
        final List<Candidate> candidates = new ArrayList<>();
        for (final Version one : now) {
            ProgressManager.checkCanceled();
            for (final Version other : was) {
                final double likeness = one.element().level() == other.element().level() ? likeness(one, other) : 0;
                if (likeness >= ALIKE) {
                    candidates.add(new Candidate(other, one, likeness));
                }
            }
        }
        candidates.sort(Comparator.comparingDouble(Candidate::likeness).reversed());
        for (final Candidate each : candidates) {
            if (!found.containsKey(each.after()) && !became.containsKey(each.before())) {
                join(each.before(), each.after());
            }
        }
    }

    private static List<Version> left(List<Version> versions, Predicate<Version> which, Map<Version, Version> done) {
        return versions.stream().filter(which).filter(each -> !done.containsKey(each))
                .filter(each -> each.pieces().size() >= ENOUGH).toList();
    }

    // The share of the pieces of both that both have: 1 for the same text
    private static double likeness(Version one, Version other) {
        final int sizes = one.pieces().size() + other.pieces().size();
        // not worth looking when the shorter one inside the longer one would not be enough
        return 2.0 * Math.min(one.pieces().size(), other.pieces().size()) < ALIKE * sizes ? 0
                : 2.0 * shared(one.pieces(), other.pieces()) / sizes;
    }

    private static int shared(Set<Integer> one, Set<Integer> other) {
        final Set<Integer> shorter = one.size() <= other.size() ? one : other;
        final Set<Integer> longer = shorter == one ? other : one;
        int shared = 0;
        for (final Integer piece : shorter) {
            shared += longer.contains(piece) ? 1 : 0;
        }
        return shared;
    }
}
