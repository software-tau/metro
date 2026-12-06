package stau.metro.metrics.dependency;

import com.intellij.openapi.progress.ProgressManager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Strongly connected components of a dependency graph (the dependency cycles) and their level orders. Tarjan's
 * algorithm finds every component reachable from the queried element at once, and the level of a component takes
 * into account the dependencies of all its members, so every member of a cycle gets the same component and the
 * same levels whatever the order in which the elements are queried. Iterative, so a long dependency chain cannot
 * overflow the stack. The graph must not change once the first element is queried.
 */
final class ComponentGraph<T> {

    record Component<T>(Set<T> members, int levelOrder, int adjustedLevelOrder) {
    }

    private record Frame<T>(T element, Iterator<T> successors) {
    }

    /**
     * A component as found, with what the reachable counts need: its position in the order found, the components
     * its members depend on and those found so far that depend on it, the first of the consecutive bits that stand
     * for its members, and once worked out the number of elements reachable from it.
     */
    private static final class Found<T> {

        final Component<T> component;
        final int position;
        final List<Found<T>> successors;
        final List<Found<T>> predecessors = new ArrayList<>();
        final int firstBit;
        // Before the component is worked out, the elements reachable from the components it depends on that passed
        // theirs on, if any; then, until the component at position keptUntil is worked out, the elements reachable
        // from it. One bit each, and null otherwise.
        BitSet reachable;
        int keptUntil = -1;
        // components it depends on that are still to be worked out
        int successorsLeft;
        int reachableCount;

        Found(Component<T> component, int position, List<Found<T>> successors, int firstBit) {
            this.component = component;
            this.position = position;
            this.successors = successors;
            this.firstBit = firstBit;
            this.successorsLeft = successors.size();
        }

        int endBit() {
            return firstBit + component.members().size();
        }
    }

    // A component that depends on this many components still to be worked out gathers their sets as they are worked
    // out, rather than have each keep its own for it: below that, the set it would hold the whole time costs more
    // than the few it saves (measured on random and layered graphs of 50,000 elements)
    private static final int GATHER_FROM = 16;

    private final Function<T, Set<T>> successors;
    // every element that has successors, searched before the first count; null once searched
    private Supplier<? extends Iterable<T>> elements;
    private final Map<T, Found<T>> components = new HashMap<>();
    // Tarjan's algorithm finds a component after every component it depends on, in this call and in the earlier
    // ones, so in this order the successors of a component come before it (reverse topological order)
    private final List<Found<T>> foundOrder = new ArrayList<>();
    // elements of the components found so far: the members of the next one get the bits from here on
    private int bitsUsed = 0;
    // the components at the positions below this one have their reachable elements worked out
    private int closedComponents = 0;
    // bit sets of reachable elements held now, and the most held at once, for the tests
    private int setsHeld = 0;
    private int mostSetsHeld = 0;

    /**
     * A graph whose elements are only known as they are queried. The reachable counts stay right, but an element
     * found after the counts of the elements it reaches were worked out walks those elements again.
     */
    ComponentGraph(Function<T, Set<T>> successors) {
        this(successors, List::of);
    }

    /**
     * A graph that knows its elements: those it gets, read on the first reachable count, must include every element
     * with a successor, so that the first count finds every component and every component that depends on each. An
     * element left out costs time, not correctness.
     */
    ComponentGraph(Function<T, Set<T>> successors, Supplier<? extends Iterable<T>> elements) {
        this.successors = successors;
        this.elements = elements;
    }

    Component<T> component(T element) {
        return found(element).component;
    }

    private Found<T> found(T element) {
        final Found<T> out = components.get(element);
        if (out != null) {
            return out;
        }
        findComponentsFrom(element);
        return components.get(element);
    }

    /**
     * Number of other elements reachable from the element, following its successors any number of steps. Worked out
     * on the components, in the order found: the elements reachable from a component are its members and those
     * reachable from each component it depends on, which come earlier, a bit set per component. Every component
     * found up to the one of the element is worked out at once, in O(V·E/64) bit operations at worst for V elements
     * and E edges between components, and the members of a cycle share the count. The first count searches every
     * element the graph was given, so that every component is found before any is worked out.
     * <p>
     * The set of a component holds a bit for each element found up to it, up to V/8 bytes, and lives only while a
     * component that depends on it still needs it: it is passed on at once to those that depend on it and already
     * gather a set, or to one of them that starts gathering, and kept for the others until the last of them is
     * worked out. So a chain or a tree holds a few sets at a time, and a random sparse graph of 50,000 elements about
     * 20 MB of them (instead of 112 MB, every set); what still makes them pile up is many components each waiting
     * for several others found much later. At worst every set is held at once, V²/16 bytes in all (156 MB for 50,000
     * elements). A component found after the sets it needs were dropped, which only happens to an element the graph
     * was not given, walks the components it reaches again instead.
     */
    int reachableCount(T element) {
        if (elements != null) {
            for (final T each : elements.get()) {
                found(each);
            }
            elements = null;
        }
        final Found<T> start = found(element);
        while (closedComponents <= start.position) {
            ProgressManager.checkCanceled();
            final Found<T> component = foundOrder.get(closedComponents);
            // every bit of a successor is below those of the component, so a set made to its size never grows
            final BitSet reachable = (component.reachable != null) ? component.reachable
                    : newSet(component.endBit());
            reachable.set(component.firstBit, component.endBit());
            for (final Found<T> successor : component.successors) {
                addReachable(successor, reachable);
            }
            // the element itself is not counted
            component.reachableCount = reachable.cardinality() - 1;
            component.reachable = null;
            for (final Found<T> successor : component.successors) {
                if (successor.keptUntil == component.position) {
                    successor.reachable = null;
                    setsHeld--;
                }
            }
            keepOrPassOn(component, reachable);
            closedComponents++;
        }
        return start.reachableCount;
    }

    // The components found that depend on the one just worked out are all still to be worked out. Those that gather
    // a set get its set at once. Of the others, the last found starts its own with it if it is the only one, or if
    // it depends on many components still to be worked out (GATHER_FROM): it would need the set the longest. The set
    // is kept for the rest, if any, until the last of them is worked out. Each component so makes one new set at
    // most; a component that many depend on (a class that every other uses) keeps one set for them, and one that
    // depends on many (the dependents of that class) gathers theirs as they are worked out instead of having each
    // kept for it.
    private void keepOrPassOn(Found<T> component, BitSet reachable) {
        Found<T> last = null;
        int keptUntil = -1;
        for (final Found<T> predecessor : component.predecessors) {
            predecessor.successorsLeft--;
            if (predecessor.reachable != null) {
                continue;
            }
            if (last == null || predecessor.position > last.position) {
                if (last != null) {
                    keptUntil = Math.max(keptUntil, last.position);
                }
                last = predecessor;
            } else {
                keptUntil = Math.max(keptUntil, predecessor.position);
            }
        }
        if (last != null) {
            if (keptUntil < 0 || last.successorsLeft >= GATHER_FROM) {
                last.reachable = newSet(last.endBit());
            } else {
                keptUntil = last.position;
            }
        }
        for (final Found<T> predecessor : component.predecessors) {
            if (predecessor.reachable != null) {
                predecessor.reachable.or(reachable);
            }
        }
        if (keptUntil >= 0) {
            component.reachable = reachable;
            component.keptUntil = keptUntil;
        } else {
            setsHeld--;
        }
    }

    private BitSet newSet(int bits) {
        setsHeld++;
        mostSetsHeld = Math.max(mostSetsHeld, setsHeld);
        return new BitSet(bits);
    }

    int setsHeld() {
        return setsHeld;
    }

    int mostSetsHeld() {
        return mostSetsHeld;
    }

    // Adds to the set the elements reachable from a component worked out already: none if its first bit is in the set
    // already, as then every element it reaches is there too; its set if kept; else a walk over the components it
    // reaches that stops at those already in the set or whose set is kept.
    private static <T> void addReachable(Found<T> from, BitSet reachable) {
        if (reachable.get(from.firstBit)) {
            return;
        }
        if (from.reachable != null) {
            reachable.or(from.reachable);
            return;
        }
        final Deque<Found<T>> pending = new ArrayDeque<>();
        pending.push(from);
        while (!pending.isEmpty()) {
            final Found<T> component = pending.pop();
            if (reachable.get(component.firstBit)) {
                continue;
            }
            if (component.reachable != null) {
                reachable.or(component.reachable);
                continue;
            }
            reachable.set(component.firstBit, component.endBit());
            for (final Found<T> successor : component.successors) {
                pending.push(successor);
            }
        }
    }

    private void findComponentsFrom(T start) {
        // Elements of components found earlier are already in components and are never revisited
        final Map<T, Integer> index = new HashMap<>();
        final Map<T, Integer> lowLink = new HashMap<>();
        final Deque<T> stack = new ArrayDeque<>();
        final Deque<Frame<T>> calls = new ArrayDeque<>();
        push(start, index, lowLink, stack, calls);
        while (!calls.isEmpty()) {
            ProgressManager.checkCanceled();
            final Frame<T> frame = calls.peek();
            final T element = frame.element();
            if (frame.successors().hasNext()) {
                final T successor = frame.successors().next();
                if (components.containsKey(successor)) {
                    continue;
                }
                if (index.containsKey(successor)) {
                    // not in a finished component, so still on the stack
                    lowLink.put(element, Math.min(lowLink.get(element), index.get(successor)));
                } else {
                    push(successor, index, lowLink, stack, calls);
                }
                continue;
            }
            calls.pop();
            final Frame<T> caller = calls.peek();
            if (caller != null) {
                lowLink.put(caller.element(), Math.min(lowLink.get(caller.element()), lowLink.get(element)));
            }
            if (lowLink.get(element).equals(index.get(element))) {
                popComponent(element, stack);
            }
        }
    }

    private void push(T element, Map<T, Integer> index, Map<T, Integer> lowLink, Deque<T> stack,
                      Deque<Frame<T>> calls) {
        final int position = index.size();
        index.put(element, position);
        lowLink.put(element, position);
        stack.push(element);
        calls.push(new Frame<>(element, successors.apply(element).iterator()));
    }

    // Every component this one depends on has been found already, as Tarjan's algorithm finds them in reverse
    // topological order
    private void popComponent(T root, Deque<T> stack) {
        final Set<T> members = new HashSet<>();
        T member;
        do {
            member = stack.pop();
            members.add(member);
        } while (!member.equals(root));
        final Set<Found<T>> dependencyComponents = new HashSet<>();
        for (final T element : members) {
            for (final T dependency : successors.apply(element)) {
                if (!members.contains(dependency)) {
                    dependencyComponents.add(components.get(dependency));
                }
            }
        }
        int levelOrder = 0;
        int adjustedLevelOrder = 0;
        for (final Found<T> dependencyComponent : dependencyComponents) {
            levelOrder = Math.max(levelOrder, dependencyComponent.component.levelOrder());
            adjustedLevelOrder = Math.max(adjustedLevelOrder, dependencyComponent.component.adjustedLevelOrder());
        }
        final Component<T> component = new Component<>(Collections.unmodifiableSet(members), levelOrder + 1,
                adjustedLevelOrder + members.size());
        final Found<T> found = new Found<>(component, foundOrder.size(), List.copyOf(dependencyComponents), bitsUsed);
        for (final Found<T> dependencyComponent : dependencyComponents) {
            dependencyComponent.predecessors.add(found);
        }
        foundOrder.add(found);
        bitsUsed += members.size();
        for (final T element : members) {
            components.put(element, found);
        }
    }
}
