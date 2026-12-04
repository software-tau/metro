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
     * its members depend on, the first of the consecutive bits that stand for its members, and once worked out the
     * elements reachable from it, one bit each.
     */
    private static final class Found<T> {

        final Component<T> component;
        final int position;
        final List<Found<T>> successors;
        final int firstBit;
        BitSet reachable;
        int reachableCount;

        Found(Component<T> component, int position, List<Found<T>> successors, int firstBit) {
            this.component = component;
            this.position = position;
            this.successors = successors;
            this.firstBit = firstBit;
        }
    }

    private final Function<T, Set<T>> successors;
    private final Map<T, Found<T>> components = new HashMap<>();
    // Tarjan's algorithm finds a component after every component it depends on, in this call and in the earlier
    // ones, so in this order the successors of a component come before it (reverse topological order)
    private final List<Found<T>> foundOrder = new ArrayList<>();
    // elements of the components found so far: the members of the next one get the bits from here on
    private int bitsUsed = 0;
    // the components at the positions below this one have their reachable elements worked out
    private int closedComponents = 0;

    ComponentGraph(Function<T, Set<T>> successors) {
        this.successors = successors;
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
     * and E edges between components, and the members of a cycle share the count.
     * <p>
     * The bit sets are kept for the components found later: the set of a component holds a bit for each element
     * found up to it, so for V elements they take V²/16 bytes in all at worst (25 MB for 20,000 elements).
     */
    int reachableCount(T element) {
        final Found<T> start = found(element);
        while (closedComponents <= start.position) {
            ProgressManager.checkCanceled();
            final Found<T> component = foundOrder.get(closedComponents);
            final int endBit = component.firstBit + component.component.members().size();
            // every bit of a successor is below those of the component, so the set never grows
            final BitSet reachable = new BitSet(endBit);
            reachable.set(component.firstBit, endBit);
            for (final Found<T> successor : component.successors) {
                reachable.or(successor.reachable);
            }
            component.reachable = reachable;
            // the element itself is not counted
            component.reachableCount = reachable.cardinality() - 1;
            closedComponents++;
        }
        return start.reachableCount;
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
        foundOrder.add(found);
        bitsUsed += members.size();
        for (final T element : members) {
            components.put(element, found);
        }
    }
}
