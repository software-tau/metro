package stau.metro.metrics.dependency;

import junit.framework.TestCase;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

public class MethodCallMapTest extends TestCase {

    // guard: the map must not keep the references, which retain the AST of the files that make them
    public void testHoldsNoReferences() {
        final List<Class<?>> classes = new ArrayList<>(List.of(MethodCallMap.class));
        classes.addAll(List.of(MethodCallMap.class.getDeclaredClasses()));   // the Calls record
        for (final Class<?> type : classes) {
            for (final Field field : type.getDeclaredFields()) {
                assertFalse(field.toString(), field.getGenericType().getTypeName().contains("PsiReference"));
            }
        }
    }
}
