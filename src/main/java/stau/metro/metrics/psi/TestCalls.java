package stau.metro.metrics.psi;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// The calls that the test metrics recognise in a test method, in one place: the assertions (of JUnit, TestNG,
/// AssertJ, Truth, Hamcrest, Mockito and Kotest) and the dynamic tests of JUnit 5. Java and Kotlin share them; each language tells the qualified name of what a call resolves to.
///
/// A call is an assertion when:
///
/// - its name starts with `assert` or is `fail` (JUnit, TestNG, AssertJ, Truth, Hamcrest, Kotlin's `assert`...): the
///   name is enough and the call is not resolved; or
/// - it resolves to one of the methods of [#ASSERTION_METHODS], whatever its name: the methods that verify but do not
///   start with `assert`, as Mockito's `verify`. These are told by qualified name because a plain `verify(...)` or
///   `then(...)` is often some other method; or
/// - its name starts with `should` and it resolves to a function of a package of [#KOTEST_ASSERTION_PACKAGES]: the
///   assertions of Kotest (`shouldBe`, `shouldNotBe`, `shouldThrow`, `shouldContain`, the infix `should`...), told by
///   package as they are many. The matchers that `should` takes (`beEmpty()`, `containExactly(...)`) do not start
///   with `should`, so they do not count again.
///
/// Only the call that starts a chain counts: `assertThat(x).isNotNull().hasSize(2)` is one assertion, and
/// `verify(mock, times(2)).run()` is one. Each Kotest assertion counts, chained ones too, as each checks something.
public final class TestCalls {

    /// The methods recognised as assertions by qualified name, as `class.method`, with the functions of Kotlin as
    /// `package.function`. The Kotlin functions of Mockito are those of `mockito-kotlin`. The `assertThat` entries
    /// are also told by their name; they are here so that the list is the whole of what is recognised.
    public static final Set<String> ASSERTION_METHODS = Set.of(
            "org.assertj.core.api.Assertions.assertThat",
            "org.assertj.core.api.BDDAssertions.then",
            "com.google.common.truth.Truth.assertThat",
            "org.hamcrest.MatcherAssert.assertThat",
            "org.mockito.Mockito.verify",
            "org.mockito.Mockito.verifyNoMoreInteractions",
            "org.mockito.Mockito.verifyNoInteractions",
            "org.mockito.Mockito.verifyZeroInteractions",
            "org.mockito.BDDMockito.then",
            "org.mockito.InOrder.verify",
            "org.mockito.InOrder.verifyNoMoreInteractions",
            "org.mockito.MockedStatic.verify",
            "org.mockito.MockedStatic.verifyNoMoreInteractions",
            "org.mockito.MockedStatic.verifyNoInteractions",
            "org.mockito.kotlin.verify",
            "org.mockito.kotlin.verifyNoMoreInteractions",
            "org.mockito.kotlin.verifyNoInteractions",
            "org.mockito.kotlin.verifyBlocking",
            "org.mockito.kotlin.then");

    /// The packages whose functions starting with `should` are assertions: those of Kotest's matchers and assertions
    /// (`io.kotest.matchers.shouldBe`, `io.kotest.assertions.throwables.shouldThrow`), their subpackages included.
    public static final List<String> KOTEST_ASSERTION_PACKAGES = List.of("io.kotest.matchers", "io.kotest.assertions");

    private static final String KOTEST_ASSERTION_PREFIX = "should";

    /// The method that creates a dynamic test of JUnit 5: each call of it inside a `@TestFactory` method is a test
    /// case.
    public static final String DYNAMIC_TEST = "org.junit.jupiter.api.DynamicTest.dynamicTest";

    private static final String DYNAMIC_TEST_NAME = "dynamicTest";

    // The simple names of ASSERTION_METHODS: a call with another name cannot be one of them, so it is not resolved
    private static final Set<String> RESOLVED_NAMES = new HashSet<>();

    static {
        for (final String method : ASSERTION_METHODS) {
            RESOLVED_NAMES.add(method.substring(method.lastIndexOf('.') + 1));
        }
    }

    private TestCalls() {
    }

    /// Whether the name alone tells an assertion: it starts with `assert` or is `fail`.
    public static boolean isAssertionName(@NotNull String name) {
        return name.startsWith("assert") || name.equals("fail");
    }

    /// Whether a call of this name may be an assertion: [#isAssertionName], the name of one of [#ASSERTION_METHODS]
    /// or a name starting with `should`, for the caller to resolve.
    public static boolean mayBeAssertion(@NotNull String name) {
        return isAssertionName(name) || RESOLVED_NAMES.contains(name) || name.startsWith(KOTEST_ASSERTION_PREFIX);
    }

    /// Whether the qualified name (see [#qualifiedName]) is that of one of [#ASSERTION_METHODS], or that of a function
    /// starting with `should` in one of [#KOTEST_ASSERTION_PACKAGES] (in Java, of a class of such a package, as
    /// `io.kotest.matchers.ShouldKt.shouldBe`).
    public static boolean isAssertionMethod(@Nullable String qualifiedName) {
        if (qualifiedName == null) {
            return false;
        }
        if (ASSERTION_METHODS.contains(qualifiedName)) {
            return true;
        }
        if (!qualifiedName.substring(qualifiedName.lastIndexOf('.') + 1).startsWith(KOTEST_ASSERTION_PREFIX)) {
            return false;
        }
        for (final String kotest : KOTEST_ASSERTION_PACKAGES) {
            if (qualifiedName.startsWith(kotest + ".")) {
                return true;
            }
        }
        return false;
    }

    /// Whether a call of this name may create a dynamic test, for the caller to resolve.
    public static boolean mayBeDynamicTest(@NotNull String name) {
        return DYNAMIC_TEST_NAME.equals(name);
    }

    /// Whether the qualified name is that of [#DYNAMIC_TEST].
    public static boolean isDynamicTestMethod(@Nullable String qualifiedName) {
        return DYNAMIC_TEST.equals(qualifiedName);
    }

    /// `class.method` of a method of Java, `null` for one without a class with a qualified name.
    public static @Nullable String qualifiedName(@Nullable PsiMethod method) {
        final PsiClass owner = method == null ? null : method.getContainingClass();
        final String ownerName = owner == null ? null : owner.getQualifiedName();
        return ownerName == null ? null : ownerName + "." + method.getName();
    }
}
