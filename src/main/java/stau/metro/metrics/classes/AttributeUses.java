package stau.metro.metrics.classes;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Measurement;
import stau.metro.core.MethodGroup;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The methods of a class and the attributes each one uses, from which TCC, LCC and LCOM-HS are computed, the same
/// for Java and Kotlin. The methods and the attributes are those of LCOM ([LackOfCohesionOfMethodsClassCalculator]),
/// given by index; a method is visible when it is not private.
///
/// A method uses an attribute that its body accesses, and the attributes that the methods of the class it calls use,
/// directly or through a chain of such calls, as Bieman and Kang define it: calling a getter uses the field that the
/// getter reads. All three metrics read this relation.
public final class AttributeUses {

    private final int attributes;
    private final boolean[] visible;
    private final BitSet[] accessed;
    private final BitSet[] calls;
    private BitSet[] used;

    /// No method visible, accessing an attribute or calling another one yet.
    public AttributeUses(int methods, int attributes) {
        this.attributes = attributes;
        this.visible = new boolean[methods];
        this.accessed = new BitSet[methods];
        this.calls = new BitSet[methods];
        for (int i = 0; i < methods; i++) {
            accessed[i] = new BitSet(attributes);
            calls[i] = new BitSet(methods);
        }
    }

    /// Marks the method as visible, one of those whose pairs TCC and LCC count.
    public void visible(int method) {
        visible[method] = true;
    }

    /// The body of the method accesses the attribute.
    public void access(int method, int attribute) {
        accessed[method].set(attribute);
        used = null;
    }

    /// The body of the method calls the other method of the class.
    public void call(int method, int callee) {
        calls[method].set(callee);
        used = null;
    }

    /// TCC, Tight Class Cohesion: of the pairs of visible methods, those that use some attribute in common, as a
    /// ratio of pairs. No value with fewer than two visible methods or without attributes.
    public void tightClassCohesion(@NotNull Measurement out) {
        final int[] methods = visibleMethods();
        if (methods.length < 2 || attributes == 0) {
            return;
        }
        long connected = 0;
        for (int i = 0; i < methods.length; i++) {
            for (int j = i + 1; j < methods.length; j++) {
                if (shareAttribute(methods[i], methods[j])) {
                    connected++;
                }
            }
        }
        out.ratio(connected, pairs(methods.length));
    }

    /// LCC, Loose Class Cohesion: as TCC, but a pair of visible methods also counts when a chain of visible methods,
    /// each one using an attribute in common with the next, joins them. No value when TCC has none.
    public void looseClassCohesion(@NotNull Measurement out) {
        final int[] methods = visibleMethods();
        if (methods.length < 2 || attributes == 0) {
            return;
        }
        final int[] parent = new int[methods.length];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < methods.length; i++) {
            for (int j = i + 1; j < methods.length; j++) {
                if (shareAttribute(methods[i], methods[j])) {
                    parent[find(parent, i)] = find(parent, j);
                }
            }
        }
        final int[] sizes = new int[methods.length];
        for (int i = 0; i < methods.length; i++) {
            sizes[find(parent, i)]++;
        }
        long connected = 0;
        for (final int size : sizes) {
            connected += pairs(size);
        }
        out.ratio(connected, pairs(methods.length));
    }

    /// LCOM-HS, the lack of cohesion of Henderson-Sellers: `(mean of the methods using each attribute - m) / (1 - m)`,
    /// with `m` the number of methods, visible or not. From 0, every method uses every attribute, to 1, an attribute is
    /// used by one method on average; above 1, up to 2, only when some attribute is used by none. No value with fewer
    /// than two methods or without attributes.
    public void lackOfCohesionHendersonSellers(@NotNull Measurement out) {
        final int methods = visible.length;
        if (methods < 2 || attributes == 0) {
            return;
        }
        long uses = 0;
        for (final BitSet attributesUsed : used()) {
            uses += attributesUsed.cardinality();
        }
        final double mean = (double) uses / attributes;
        // the same as (mean - m) / (1 - m), without the -0.0 of a class whose methods all use all its attributes
        out.value((methods - mean) / (methods - 1));
    }

    /// LCOM4: the number of clusters the methods form when two of them are linked by an attribute that both access or
    /// by one calling the other directly (not through a chain of calls: the attributes a call reaches are not the ones
    /// the method accesses). A class without methods has none.
    public int linkedClusters() {
        final int[] parent = links();
        int clusters = 0;
        for (int method = 0; method < parent.length; method++) {
            if (parent[method] == method) {
                clusters++;
            }
        }
        return clusters;
    }

    /// The clusters that [#linkedClusters] counts, in the order of the first method of each, with what links their
    /// methods.
    ///
    /// @param methods    the methods, by index
    /// @param attributes the attributes, by index
    public @NotNull List<MethodGroup> linkedGroups(@NotNull List<? extends PsiElement> methods,
                                                   @NotNull List<? extends PsiElement> attributes) {
        final int[] parent = links();
        final Map<Integer, List<MethodGroup.Member>> groups = new LinkedHashMap<>();
        for (int method = 0; method < parent.length; method++) {
            groups.computeIfAbsent(find(parent, method), root -> new ArrayList<>()).add(new MethodGroup.Member(
                    methods.get(method), elements(accessed[method], attributes), elements(calls[method], methods)));
        }
        return groups.values().stream().map(MethodGroup::new).toList();
    }

    private static List<PsiElement> elements(BitSet indices, List<? extends PsiElement> elements) {
        return indices.stream().<PsiElement>mapToObj(elements::get).toList();
    }

    // The clusters of linked methods, each one a tree: the parent of each method, itself for the one that stands for
    // its cluster
    private int[] links() {
        final int[] parent = new int[visible.length];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }
        final int[] firstUser = new int[attributes];
        Arrays.fill(firstUser, -1);
        for (int method = 0; method < parent.length; method++) {
            for (int attribute = accessed[method].nextSetBit(0); attribute >= 0;
                 attribute = accessed[method].nextSetBit(attribute + 1)) {
                if (firstUser[attribute] < 0) {
                    firstUser[attribute] = method;
                } else {
                    union(parent, method, firstUser[attribute]);
                }
            }
            for (int callee = calls[method].nextSetBit(0); callee >= 0; callee = calls[method].nextSetBit(callee + 1)) {
                union(parent, method, callee);
            }
        }
        return parent;
    }

    private static void union(int[] parent, int a, int b) {
        parent[find(parent, a)] = find(parent, b);
    }

    private int[] visibleMethods() {
        int count = 0;
        for (final boolean isVisible : visible) {
            if (isVisible) {
                count++;
            }
        }
        final int[] methods = new int[count];
        int next = 0;
        for (int i = 0; i < visible.length; i++) {
            if (visible[i]) {
                methods[next++] = i;
            }
        }
        return methods;
    }

    private boolean shareAttribute(int a, int b) {
        return used()[a].intersects(used()[b]);
    }

    // The attributes each method accesses, plus those that the methods it reaches by calls access
    private BitSet[] used() {
        if (used == null) {
            used = new BitSet[visible.length];
            for (int i = 0; i < visible.length; i++) {
                final BitSet reached = new BitSet(visible.length);
                final Deque<Integer> pending = new ArrayDeque<>();
                reached.set(i);
                pending.push(i);
                final BitSet attributesUsed = new BitSet(attributes);
                while (!pending.isEmpty()) {
                    final int method = pending.pop();
                    attributesUsed.or(accessed[method]);
                    for (int callee = calls[method].nextSetBit(0); callee >= 0;
                         callee = calls[method].nextSetBit(callee + 1)) {
                        if (!reached.get(callee)) {
                            reached.set(callee);
                            pending.push(callee);
                        }
                    }
                }
                used[i] = attributesUsed;
            }
        }
        return used;
    }

    private static long pairs(long methods) {
        return methods * (methods - 1) / 2;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }
}
