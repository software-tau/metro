package stau.metro.metrics.psi;

import com.intellij.psi.*;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiTreeUtil;

import java.util.HashSet;
import java.util.Set;

/// The JUnit (and TestNG) elements the test metrics count: test methods, test cases and assertion calls. They read
/// PSI, so they run inside a read action.
public final class JUnitElements {

    private static final String JUNIT3_TEST_CASE = "junit.framework.TestCase";

    // JUnit 4, JUnit 5 and TestNG
    private static final String[] TEST_ANNOTATIONS = {
            "org.junit.Test",
            "org.junit.jupiter.api.Test",
            "org.testng.annotations.Test",
    };

    private JUnitElements() {
    }

    /// A call, inside a test method ([#isTestMethod]), of a method whose name starts with `assert` or is `fail`.
    /// The name is enough: the called method is not resolved. A call in a lambda counts for the method that holds
    /// the lambda.
    public static boolean isAssertCall(PsiMethodCallExpression call) {
        final String name = call.getMethodExpression().getReferenceName();
        if (name == null || !(name.startsWith("assert") || name.equals("fail"))) {
            return false;
        }
        final PsiMethod method = PsiTreeUtil.getParentOfType(call, PsiMethod.class, true, PsiClass.class);
        return method != null && isTestMethod(method);
    }

    /// A class that declares a test method annotated with a test annotation, or inherits one from a superclass, or
    /// extends JUnit 3's `junit.framework.TestCase`.
    public static boolean isTestCase(PsiClass aClass) {
        if (aClass == null || aClass.isInterface() || aClass.isEnum() || aClass.isAnnotationType()) {
            return false;
        }
        if (InheritanceUtil.isInheritor(aClass, JUNIT3_TEST_CASE)) {
            return true;
        }
        final Set<PsiClass> visited = new HashSet<>();
        for (PsiClass current = aClass; current != null && visited.add(current); current = current.getSuperClass()) {
            for (final PsiMethod method : current.getMethods()) {
                if (hasTestAnnotation(method)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// A method annotated with a JUnit 4, JUnit 5 or TestNG test annotation, or, JUnit 3 style, a public method
    /// returning `void` whose name starts with `test`, declared in a test case ([#isTestCase]).
    public static boolean isTestMethod(PsiMethod method) {
        if (hasTestAnnotation(method)) {
            return true;
        }
        if (method.isConstructor() || !method.hasModifierProperty(PsiModifier.PUBLIC)
                || !PsiTypes.voidType().equals(method.getReturnType()) || !method.getName().startsWith("test")) {
            return false;
        }
        return isTestCase(method.getContainingClass());
    }

    private static boolean hasTestAnnotation(PsiMethod method) {
        for (final String annotation : TEST_ANNOTATIONS) {
            if (method.hasAnnotation(annotation)) {
                return true;
            }
        }
        return false;
    }
}
