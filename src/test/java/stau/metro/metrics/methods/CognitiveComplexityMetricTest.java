package stau.metro.metrics.methods;

import stau.metro.help.MetricHelpRenderer;
import stau.metro.testutil.MetricTestCase;

import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/**
 * Expected values follow SonarSource's Cognitive Complexity white paper
 * (https://www.sonarsource.com/docs/CognitiveComplexity.pdf).
 */
public class CognitiveComplexityMetricTest extends MetricTestCase {

    public void testNestedIf() {
        // if +1, if +2 (nesting = 1)
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class A {
                    void m(boolean a, boolean b) {
                        if (a) {
                            if (b) {
                                doSomething();
                            }
                        }
                    }
                    void doSomething() {}
                }
                """);
        assertEquals(3.0, values.get("A.m"));
    }

    public void testIfInsideLoop() {
        // sumOfPrimes: for +1, for +2 (nesting = 1), if +3 (nesting = 2), continue OUT +1
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class A {
                    int sumOfPrimes(int max) {
                        int total = 0;
                        OUT: for (int i = 1; i <= max; ++i) {
                            for (int j = 2; j < i; ++j) {
                                if (i % j == 0) {
                                    continue OUT;
                                }
                            }
                            total += i;
                        }
                        return total;
                    }
                }
                """);
        assertEquals(7.0, values.get("A.sumOfPrimes"));
    }

    public void testLoopInsideIf() {
        // if +1, for +2 (nesting = 1), while +3 (nesting = 2), catch +1, if +2 (nesting = 1)
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class A {
                    void myMethod(boolean condition1, boolean condition2) {
                        try {
                            if (condition1) {
                                for (int i = 0; i < 10; i++) {
                                    while (condition2) { }
                                }
                            }
                        } catch (IllegalStateException | IllegalArgumentException e) {
                            if (condition2) { }
                        }
                    }
                }
                """);
        assertEquals(9.0, values.get("A.myMethod"));
    }

    public void testRecursionCountsOncePerMethodAlsoFromALambda() {
        // fib: ?: +1, recursion +1 (two recursive calls, one method); walk: recursion +1 from inside the lambda
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                import java.util.List;
                class C {
                    int fib(int n) { return n < 2 ? n : fib(n - 1) + fib(n - 2); }
                    void walk(List<List<?>> n) { n.forEach(c -> walk(null)); }
                }
                """);
        assertEquals(2.0, values.get("C.fib"));
        assertEquals(1.0, values.get("C.walk"));
    }

    public void testEachNewSequenceOfLikeOperatorsCountsInReadingOrder() {
        // mixed: ||, &&, || are three sequences (white paper, "Sequences of logical operators")
        // paren: the parenthesized && is a sequence of its own, as in the paper's a && !(b && c)
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class C {
                    boolean like(boolean a, boolean b, boolean c, boolean d) { return a && b && c && d; }
                    boolean mixed(boolean a, boolean b, boolean c, boolean d) { return a || b && c || d; }
                    boolean paper(boolean a, boolean b, boolean c, boolean d, boolean e, boolean f) {
                        return a && b && c || d || e && f;
                    }
                    boolean paren(boolean a, boolean b, boolean c) { return a && (b && c); }
                }
                """);
        assertEquals(1.0, values.get("C.like"));
        assertEquals(3.0, values.get("C.mixed"));
        assertEquals(3.0, values.get("C.paper"));
        assertEquals(2.0, values.get("C.paren"));
    }

    public void testElseIfChainHasNoNestingIncrement() {
        // toRegexp from SonarQube's WildcardPattern (white paper, appendix C): each else if and else adds 1,
        // and the ifs inside the else if (ch == '*') branch are nested at the level of the chain, not deeper
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class WildcardPattern {
                    private static final String SPECIAL_CHARS = "()[]^$.{}+|";

                    private static String toRegexp(String antPattern, String directorySeparator) {
                        final String escapedDirectorySeparator = '\\\\' + directorySeparator;
                        final StringBuilder sb = new StringBuilder(antPattern.length());
                        sb.append('^');
                        int i = antPattern.startsWith("/") || antPattern.startsWith("\\\\") ? 1 : 0;
                        while (i < antPattern.length()) {
                            final char ch = antPattern.charAt(i);
                            if (SPECIAL_CHARS.indexOf(ch) != -1) {
                                sb.append('\\\\').append(ch);
                            } else if (ch == '*') {
                                if (i + 1 < antPattern.length() && antPattern.charAt(i + 1) == '*') {
                                    if (i + 2 < antPattern.length() && isSlash(antPattern.charAt(i + 2))) {
                                        sb.append("(?:.*").append(escapedDirectorySeparator).append("|)");
                                        i += 2;
                                    } else {
                                        sb.append(".*");
                                        i += 1;
                                    }
                                } else {
                                    sb.append("[^").append(escapedDirectorySeparator).append("]*?");
                                }
                            } else if (ch == '?') {
                                sb.append("[^").append(escapedDirectorySeparator).append("]");
                            } else if (isSlash(ch)) {
                                sb.append(escapedDirectorySeparator);
                            } else {
                                sb.append(ch);
                            }
                            i++;
                        }
                        sb.append('$');
                        return sb.toString();
                    }

                    private static boolean isSlash(char ch) {
                        return ch == '/' || ch == '\\\\';
                    }
                }
                """);
        assertEquals(20.0, values.get("WildcardPattern.toRegexp"));
    }

    public void testConditionsAndHeadersAreNestedInTheirStructure() {
        // a ?: in the condition, header or selector of a structure is enclosed by it: one level deeper
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class C {
                    int cond(boolean a, int x, int y) { if (a ? x < y : x > y) { return 1; } return 0; }
                    void header(int n, boolean s) { for (int i = 0; i < n; i += s ? 1 : 2) { } }
                    void chain(boolean a, int x) {
                        while (x > 0) {
                            if (a ? x < 2 : x > 3) { x--; } else if (a ? x < 1 : x > 4) { x++; }
                        }
                    }
                    int selector(boolean a) { switch (a ? 1 : 2) { default: return 0; } }
                }
                """);
        // if +1, ?: +2
        assertEquals(3.0, values.get("C.cond"));
        // for +1, ?: +2
        assertEquals(3.0, values.get("C.header"));
        // while +1, if +2, ?: +3, else if +1, ?: +3 (the condition of the else if is at the level of the chain, + 1)
        assertEquals(10.0, values.get("C.chain"));
        // switch +1, ?: +2
        assertEquals(3.0, values.get("C.selector"));
    }

    public void testACallFromAMethodOfAnAnonymousClassIsNotRecursion() {
        // the call is in run(), another method; from a lambda it is recursion
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class R {
                    Runnable anonymous(int n) { return new Runnable() { public void run() { anonymous(n - 1); } }; }
                    Runnable lambda(int n) { return () -> lambda(n - 1); }
                }
                """);
        assertEquals(0.0, values.get("R.anonymous"));
        assertEquals(1.0, values.get("R.lambda"));
    }

    // The help compares these examples with SonarQube: the value that it gives for this plugin is the one calculated
    public void testTheExamplesOfTheHelpHaveTheValuesItGives() {
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class H {
                    void condition(boolean a, boolean b, boolean c) { if (a ? b : c) { } }
                    int fib(int n) { return n < 2 ? n : fib(n - 1) + fib(n - 2); }
                    boolean last(boolean a, boolean b, boolean c) { return a && (b && c); }
                    boolean middle(boolean a, boolean b, boolean c, boolean d) { return a || (b && c) || d; }
                }
                """);
        assertEquals(Map.of("H.condition", 3.0, "H.fib", 2.0, "H.last", 2.0, "H.middle", 2.0), values);
        final Map<String, String> examples = Map.of(
                "H.condition", "if (a ? b : c)",
                "H.fib", "return n &lt; 2 ? n : fib(n - 1) + fib(n - 2)",
                "H.last", "a &amp;&amp; (b &amp;&amp; c)",
                "H.middle", "a || (b &amp;&amp; c) || d");
        final String english = english(() -> MetricHelpRenderer.explanation(MethodMetrics.COGNITIVE_COMPLEXITY));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(MethodMetrics.COGNITIVE_COMPLEXITY));
        examples.forEach((method, code) -> {
            final int value = values.get(method).intValue();
            assertTrue(english, english.contains("<code>" + code + "</code> adds " + value + " here"));
            assertTrue(spanish, spanish.contains("<code>" + code + "</code> suma " + value + " aquí"));
        });
    }

    // The help adds 1 for a method that calls itself, also from a lambda. A method reference to itself is no call (as
    // for Number of method calls), though it recurses as much as the lambda does: byReference scores 0 and byLambda
    // 1; fib, which recurses only through this::fib, scores the ?: alone, 1
    public void testAMethodReferenceToItselfIsNotRecursion() {
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                import java.util.List;
                import java.util.function.IntUnaryOperator;
                class F {
                    List<F> children;
                    void byReference(F node) { node.children.forEach(this::byReference); }
                    void byLambda(F node) { node.children.forEach(c -> byLambda(c)); }
                    int fib(int n) {
                        IntUnaryOperator f = this::fib;
                        return n < 2 ? n : f.applyAsInt(n - 1) + f.applyAsInt(n - 2);
                    }
                }
                """);
        assertEquals(0.0, values.get("F.byReference"));
        assertEquals(1.0, values.get("F.byLambda"));
        assertEquals(1.0, values.get("F.fib"));
    }
}
