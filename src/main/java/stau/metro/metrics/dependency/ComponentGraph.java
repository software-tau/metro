package stau.metro.metrics.dependency;

import com.intellij.openapi.progress.ProgressManager;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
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

    private final Function<T, Set<T>> successors;
    private final Map<T, Component<T>> components = new HashMap<>();
    // by identity: a component is a record, whose equals would compare the member sets
    private final Map<Component<T>, Integer> reachableCounts = new IdentityHashMap<>();

    ComponentGraph(Function<T, Set<T>> successors) {
        this.successors = successors;
    }

    Component<T> component(T element) {
        final Component<T> out = components.get(element);
        if (out != null) {
            return out;
        }
        findComponentsFrom(element);
        return components.get(element);
    }

    /**
     * Number of other elements reachable from the element, following its successors any number of steps. Worked out
     * on the components, breadth first, once per component: the members of a cycle share the count, and nothing but
     * the count is kept.
     */
    int reachableCount(T element) {
        final Component<T> start = component(element);
        final Integer cached = reachableCounts.get(start);
        if (cached != null) {
            return cached;
        }
        // every component reachable from start was found with it
        final Set<Component<T>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final Deque<Component<T>> pending = new ArrayDeque<>();
        visited.add(start);
        pending.add(start);
        int count = 0;
        while (!pending.isEmpty()) {
            ProgressManager.checkCanceled();
            final Component<T> component = pending.poll();
            count += component.members().size();
            for (final T member : component.members()) {
                for (final T successor : successors.apply(member)) {
                    final Component<T> successorComponent = components.get(successor);
                    if (visited.add(successorComponent)) {
                        pending.add(successorComponent);
                    }
                }
            }
        }
        // the element itself is not counted
        final int out = count - 1;
        reachableCounts.put(start, out);
        return out;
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
        int levelOrder = 0;
        int adjustedLevelOrder = 0;
        for (final T element : members) {
            for (final T dependency : successors.apply(element)) {
                if (!members.contains(dependency)) {
                    final Component<T> dependencyComponent = components.get(dependency);
                    levelOrder = Math.max(levelOrder, dependencyComponent.levelOrder());
                    adjustedLevelOrder = Math.max(adjustedLevelOrder, dependencyComponent.adjustedLevelOrder());
                }
            }
        }
        final Component<T> component = new Component<>(Collections.unmodifiableSet(members), levelOrder + 1,
                adjustedLevelOrder + members.size());
        for (final T element : members) {
            components.put(element, component);
        }
    }
}
