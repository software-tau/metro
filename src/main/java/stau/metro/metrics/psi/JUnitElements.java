package stau.metro.metrics.psi;

import com.intellij.psi.*;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.Set;

/// The JUnit (and TestNG) elements the test metrics count: test methods, test cases and assertion calls. They read
/// PSI, so they run inside a read action.
public final class JUnitElements {

    private static final String JUNIT3_TEST_CASE = "junit.framework.TestCase";

    // JUnit 4, JUnit 5, TestNG and Kotest's AnnotationSpec
    private static final String[] TEST_ANNOTATIONS = {
            "org.junit.Test",
            "org.junit.jupiter.api.Test",
            "org.junit.jupiter.params.ParameterizedTest",
            "org.junit.jupiter.api.RepeatedTest",
            "org.junit.jupiter.api.TestFactory",
            "org.junit.jupiter.api.TestTemplate",
            "org.testng.annotations.Test",
            "io.kotest.core.spec.style.AnnotationSpec.Test",
    };

    private static final String NESTED = "org.junit.jupiter.api.Nested";
    private static final String TEST_FACTORY = "org.junit.jupiter.api.TestFactory";

    // JUnit 5 composed annotations carry this one, directly or through another annotation
    private static final String TESTABLE = "org.junit.platform.commons.annotation.Testable";

    private JUnitElements() {
    }

    /// A call, inside a test method ([#isTestMethod]), that is an assertion ([TestCalls]): its name starts with
    /// `assert` or is `fail`, which is enough and the called method is not resolved; or it resolves to a method
    /// recognised by its qualified name, as Mockito's `verify`. A call in a lambda, an anonymous class or a local class
    /// counts for the test method that holds it.
    public static boolean isAssertCall(PsiMethodCallExpression call) {
        final String name = call.getMethodExpression().getReferenceName();
        if (name == null || !TestCalls.mayBeAssertion(name)) {
            return false;
        }
        return isInTestMethod(call) && (TestCalls.isAssertionName(name)
                || TestCalls.isAssertionMethod(TestCalls.qualifiedName(call.resolveMethod())));
    }

    // Whether one of the methods around the element, those of the classes around it included, is a test method
    private static boolean isInTestMethod(PsiElement element) {
        PsiMethod method = PsiTreeUtil.getParentOfType(element, PsiMethod.class);
        while (method != null && !isTestMethod(method)) {
            method = PsiTreeUtil.getParentOfType(method, PsiMethod.class);
        }
        return method != null;
    }

    /// A class that declares a test method annotated with a test annotation, or inherits one from a superclass, or
    /// extends JUnit 3's `junit.framework.TestCase`, or has a [#isNested] class that is one of these, at any depth. A
    /// `@Nested` class is part of its outer class, so it is not a test case of its own.
    public static boolean isTestCase(PsiClass aClass) {
        return aClass != null && !isNested(aClass) && hasTests(aClass);
    }

    /// A class that JUnit 5 runs as a part of the test class that holds it: a class annotated with
    /// `org.junit.jupiter.api.Nested` inside another class.
    public static boolean isNested(PsiClass aClass) {
        return aClass != null && aClass.getContainingClass() != null && aClass.hasAnnotation(NESTED);
    }

    private static boolean hasTests(PsiClass aClass) {
        if (aClass.isInterface() || aClass.isEnum() || aClass.isAnnotationType()) {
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
        for (final PsiClass inner : aClass.getInnerClasses()) {
            if (isNested(inner) && hasTests(inner)) {
                return true;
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

    /// The test cases that a test method stands for: 0 if it is not a test method ([#isTestMethod]), 1 if it is, and, for
    /// a `@TestFactory` method, the number of `DynamicTest.dynamicTest(...)` calls written in it (at least 1: a factory
    /// whose tests are not written in it, as one that calls a helper, counts 1). A call in a loop or in a lambda counts
    /// once, as the number of times it runs is not known.
    public static int testCount(@NotNull PsiMethod method) {
        if (!isTestMethod(method)) {
            return 0;
        }
        if (!method.hasAnnotation(TEST_FACTORY) || method.getBody() == null) {
            return 1;
        }
        final int[] dynamicTests = {0};
        method.getBody().accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@NotNull PsiMethodCallExpression call) {
                super.visitMethodCallExpression(call);
                final String name = call.getMethodExpression().getReferenceName();
                if (name != null && TestCalls.mayBeDynamicTest(name)
                        && TestCalls.isDynamicTestMethod(TestCalls.qualifiedName(call.resolveMethod()))) {
                    dynamicTests[0]++;
                }
            }
        });
        return Math.max(1, dynamicTests[0]);
    }

    /// Whether the qualified name is that of the JUnit 5 `@TestFactory` annotation.
    public static boolean isTestFactoryAnnotation(String qualifiedName) {
        return TEST_FACTORY.equals(qualifiedName);
    }

    /// Whether the qualified name is that of a JUnit 4, JUnit 5 or TestNG test annotation.
    public static boolean isTestAnnotation(String qualifiedName) {
        for (final String annotation : TEST_ANNOTATIONS) {
            if (annotation.equals(qualifiedName)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTestAnnotation(PsiMethod method) {
        for (final String annotation : TEST_ANNOTATIONS) {
            if (method.hasAnnotation(annotation)) {
                return true;
            }
        }
        final Set<PsiClass> visited = new HashSet<>();
        for (final PsiAnnotation annotation : method.getAnnotations()) {
            if (isTestable(annotation.resolveAnnotationType(), visited)) {
                return true;
            }
        }
        return false;
    }

    /// Whether the annotation type is meta-annotated with `@Testable`, directly or through other annotations.
    private static boolean isTestable(PsiClass annotationType, Set<PsiClass> visited) {
        if (annotationType == null || !visited.add(annotationType)) {
            return false;
        }
        for (final PsiAnnotation meta : annotationType.getAnnotations()) {
            if (TESTABLE.equals(meta.getQualifiedName()) || isTestable(meta.resolveAnnotationType(), visited)) {
                return true;
            }
        }
        return false;
    }
}
