package stau.metro.metrics.dependency;

import junit.framework.TestCase;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class MethodCallMapTest extends TestCase {

    // guard: the map must not keep the references, which retain the AST of the files that make them
    public void testHoldsNoReferences() {
        final List<Class<?>> classes = new ArrayList<>(List.of(MethodCallMap.class));
        classes.addAll(List.of(MethodCallMap.class.getDeclaredClasses()));   // the Calls class
        for (final Class<?> type : classes) {
            for (final Field field : type.getDeclaredFields()) {
                assertFalse(field.toString(), field.getGenericType().getTypeName().contains("PsiReference"));
            }
        }
    }

    // the counts of a method are the sizes of the union of its own calls and those of every ancestor, a key reached
    // through two paths (a diamond) or kept by two levels once
    public void testCountsTheUnionOfTheOwnCallsAndThoseOfEveryAncestor() {
        final MethodCallMap.Calls top = calls(Set.of(1L, 2L, 3L), Set.of(1L), Set.of(2L, 3L));
        final MethodCallMap.Calls left = calls(Set.of(3L, 4L), Set.of(), Set.of(3L, 4L)).withAncestors(List.of(top));
        final MethodCallMap.Calls right = calls(Set.of(), Set.of(), Set.of()).withAncestors(List.of(top));
        final MethodCallMap.Calls bottom = calls(Set.of(2L, 5L), Set.of(5L), Set.of(2L))
                .withAncestors(List.of(left, right));
        final MethodCallMap.Calls below = calls(Set.of(1L, 6L), Set.of(1L, 6L), Set.of())
                .withAncestors(List.of(bottom, top));

        assertCounts(top, 3, 1, 2);
        assertCounts(left, 4, 1, 3);
        assertCounts(right, 3, 1, 2);
        assertCounts(bottom, 5, 2, 3);
        assertCounts(below, 6, 3, 3);
    }

    // with no ancestors in the project, a method keeps its own calls only, the same as without hierarchy
    public void testWithoutAncestorsKeepsTheOwnCalls() {
        final MethodCallMap.Calls own = calls(Set.of(7L, 8L), Set.of(), Set.of(7L));
        assertSame(own, own.withAncestors(List.of()));
        assertCounts(own, 2, 0, 1);
    }

    private static MethodCallMap.Calls calls(Set<Long> all, Set<Long> test, Set<Long> product) {
        return new MethodCallMap.Calls(all, test, product);
    }

    private static void assertCounts(MethodCallMap.Calls calls, int all, int test, int product) {
        assertEquals(all, calls.countAll());
        assertEquals(test, calls.countTest());
        assertEquals(product, calls.countProduct());
    }
}
