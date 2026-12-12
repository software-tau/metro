package stau.metro.metrics.complexity;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/// The count of the NPath complexity (Nejmeh, 1988) shared by Java ([NPathComplexity]) and Kotlin: the number of
/// acyclic execution paths through a piece of code, worked out bottom-up over the syntax tree.
///
/// Every element has a number of paths, at least 1. A leaf has 1, and an element has the product of the paths of its
/// children, which run one after the other (a block, a statement, a call and its arguments, a lambda), unless the
/// [Rules] of the language give it a value of their own from the paths of its children: a branch adds the paths of
/// its branches instead of multiplying them. The values saturate at [#CAP]: a value of [#CAP] stands for that many
/// paths or more. The walk uses no recursion, so a deep tree does not overflow the stack. It reads PSI, so it runs
/// inside a read action.
public final class PathCount {

    /// The value at which the count saturates: 10⁹ paths, far beyond any useful threshold, so that the products of
    /// a long method do not overflow.
    public static final long CAP = 1_000_000_000L;

    private PathCount() {
    }

    /// The rules of a language: the paths of the elements that are not a plain sequence of their children.
    @FunctionalInterface
    public interface Rules {

        /// The paths of the element, from the paths of its children, or `null` for the product of those paths.
        @Nullable Long paths(@NotNull PsiElement element, @NotNull Children children);
    }

    /// The paths of the children of an element, already worked out, for its [Rules].
    public interface Children {

        /// The paths of the child of the element that holds `descendant` (or is it): the paths of the descendant
        /// itself when, as is the rule, the other parts of that child are tokens, whitespace or comments. 1 for
        /// `null`, which stands for a part that is not there (an `else` that is not written, say).
        long of(@Nullable PsiElement descendant);
    }

    /// The paths of the element: the [Rules] applied from the leaves up. An element that `skips` accepts, and all
    /// that is inside it, counts as 1 path, as does `null`.
    public static long count(@Nullable PsiElement root, @NotNull Rules rules, @NotNull Predicate<PsiElement> skips) {
        if (root == null || root.getFirstChild() == null || skips.test(root)) {
            return 1;
        }
        final Deque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(root, rules, skips));
        while (true) {
            final Frame top = stack.peek();
            if (top.next < top.children.size()) {
                final PsiElement child = top.children.get(top.next);
                if (child.getFirstChild() == null || skips.test(child)) {
                    top.values[top.next++] = 1;
                } else {
                    ProgressManager.checkCanceled();
                    stack.push(new Frame(child, rules, skips));
                }
                continue;
            }
            stack.pop();
            final long value = top.value(rules);
            final Frame parent = stack.peek();
            if (parent == null) {
                return value;
            }
            parent.values[parent.next++] = value;
        }
    }

    /// The sum of the terms (not negative), saturated at [#CAP].
    public static long sum(long... terms) {
        long sum = 0;
        for (final long term : terms) {
            sum = Math.min(CAP, sum + term);
        }
        return sum;
    }

    /// The product of two values of the count (from 0 to [#CAP]), saturated at [#CAP].
    public static long times(long a, long b) {
        return Math.min(CAP, a * b);
    }

    // An element whose children are being worked out, in order
    private static final class Frame implements Children {

        // from this many children on, `of` finds the index of a child in a map instead of scanning for it: a generated
        // switch has tens of thousands of children and asks for each one
        private static final int INDEXED_FROM = 32;

        private final PsiElement element;
        private final Rules rules;
        private final Predicate<PsiElement> skips;
        private final List<PsiElement> children = new ArrayList<>();
        private final long[] values;
        private int next = 0;
        // the index of each child, made the first time a large frame is asked
        private Map<PsiElement, Integer> indices = null;

        Frame(PsiElement element, Rules rules, Predicate<PsiElement> skips) {
            this.element = element;
            this.rules = rules;
            this.skips = skips;
            for (PsiElement child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
                children.add(child);
            }
            values = new long[children.size()];
        }

        // The paths of the element, once those of its children are known
        long value(Rules rules) {
            final Long own = rules.paths(element, this);
            long value = 1;
            if (own != null) {
                value = own;
            } else {
                for (final long child : values) {
                    value = times(value, child);
                }
            }
            return Math.max(1, Math.min(CAP, value));
        }

        @Override
        public long of(@Nullable PsiElement descendant) {
            if (descendant == null) {
                return 1;
            }
            PsiElement child = descendant;
            while (child != null && child.getParent() != element) {
                child = child.getParent();
            }
            final int index = child == null ? -1 : indexOf(child);
            // not inside the element: never with the rules of the plugin, but counted on its own all the same
            return index < 0 ? count(descendant, rules, skips) : values[index];
        }

        private int indexOf(PsiElement child) {
            if (children.size() < INDEXED_FROM) {
                return children.indexOf(child);
            }
            if (indices == null) {
                indices = new IdentityHashMap<>();
                for (int i = 0; i < children.size(); i++) {
                    indices.put(children.get(i), i);
                }
            }
            final Integer index = indices.get(child);
            // a child that is not the very instance in the list: the scan finds it if it is equal to one
            return index != null ? index : children.indexOf(child);
        }
    }
}
