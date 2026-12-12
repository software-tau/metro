package stau.metro.metrics.complexity;

import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.Map;

/// `method.npath` and `class.npath-max` of Java methods (Nejmeh), with values computed by hand: `P(x)` is the paths of
/// `x`, statements in sequence multiply them and the branches of a decision add them.
public class NPathComplexityTest extends MetricTestCase {

    private int classes;

    // the paths of a method m with that body, in a class of its own for each call
    private double npath(String body) {
        final String name = "N" + ++classes;
        final Map<String, Double> values = calculate(MethodMetrics.NPATH_COMPLEXITY,
                "class " + name + " { int a, b, c; void x() {} void y() {} "
                        + "int m(int n, Object o, java.util.List<Integer> xs) throws Exception { " + body + " } }");
        final Double value = values.get(name + ".m");
        assertNotNull(values.toString(), value);
        return value;
    }

    // ---------------------------------------------------------------- sequences

    public void testAMethodWithoutBranchesHasOnePath() {
        assertEquals(1.0, npath("x(); y(); return 0;"));
        assertEquals(1.0, calculate(MethodMetrics.NPATH_COMPLEXITY, "class E { void m() { } }").get("E.m"));
    }

    // the case of the card: 2 × 2
    public void testTwoIfsInARowHaveFourPaths() {
        assertEquals(4.0, npath("if (a > 0) x(); if (b > 0) y(); return 0;"));
    }

    public void testThreeIfsInARowHaveEightPaths() {
        assertEquals(8.0, npath("if (a > 0) x(); if (b > 0) y(); if (c > 0) x(); return 0;"));
    }

    // ---------------------------------------------------------------- if

    public void testAnIfWithElseHasTwoPaths() {
        assertEquals(2.0, npath("if (a > 0) x(); else y(); return 0;"));
    }

    // 1 + (1 + 1 + 1 - 1) + 1 - 1
    public void testAnElseIfChainAddsItsBranches() {
        assertEquals(3.0, npath("if (a > 0) x(); else if (b > 0) y(); else x(); return 0;"));
    }

    // the inner if has 2, the outer one 2 + 1
    public void testNestingAddsInsteadOfMultiplying() {
        assertEquals(3.0, npath("if (a > 0) { if (b > 0) x(); } return 0;"));
    }

    // (2 × 2) + 1: the then branch is a sequence of two ifs
    public void testASequenceInsideABranchMultiplies() {
        assertEquals(5.0, npath("if (a > 0) { if (b > 0) x(); if (c > 0) y(); } return 0;"));
    }

    // ---------------------------------------------------------------- && and ||

    // P(a && b) = 2: 1 + 1 + 2 - 1
    public void testEachOperatorOfTheConditionAddsAPath() {
        assertEquals(3.0, npath("if (a > 0 && b > 0) x(); return 0;"));
        assertEquals(4.0, npath("if (a > 0 && b > 0 || c > 0) x(); return 0;"));
    }

    // a || (b && c): 1 + 2
    public void testANestedChainAddsItsOperands() {
        assertEquals(4.0, npath("if (a > 0 || b > 0 && c > 0) x(); else y(); return 0;"));
    }

    // the condition of the ternary has 3 paths: 3 + 1 + 1 - 1
    public void testAChainOutsideAConditionIsAlsoABranch() {
        assertEquals(4.0, npath("return a > 0 && b > 0 && c > 0 ? 1 : 0;"));
        assertEquals(2.0, npath("boolean t = a > 0 || b > 0; return 0;"));
    }

    // ---------------------------------------------------------------- ?:

    public void testATernaryHasTwoPaths() {
        assertEquals(2.0, npath("return a > 0 ? 1 : 2;"));
    }

    // 1 + (1 + 1 + 1 - 1) + 1 - 1
    public void testANestedTernaryAddsItsBranches() {
        assertEquals(3.0, npath("return a > 0 ? (b > 0 ? 1 : 2) : 3;"));
    }

    public void testATernaryInASequenceMultiplies() {
        assertEquals(4.0, npath("int t = a > 0 ? 1 : 2; if (b > 0) x(); return t;"));
    }

    // ---------------------------------------------------------------- loops

    public void testALoopHasItsBodyPlusTheSkippedPath() {
        assertEquals(2.0, npath("while (a > 0) x(); return 0;"));
        assertEquals(2.0, npath("do { x(); } while (a > 0); return 0;"));
        assertEquals(2.0, npath("for (int i = 0; i < n; i++) x(); return 0;"));
        assertEquals(2.0, npath("for (int i : xs) x(); return 0;"));
    }

    // body 2, plus 1; the condition of the while adds its operator
    public void testTheBodyAndTheConditionOfALoopAdd() {
        assertEquals(3.0, npath("for (int i : xs) { if (i > 0) x(); } return 0;"));
        assertEquals(3.0, npath("while (a > 0 && b > 0) x(); return 0;"));
    }

    // ---------------------------------------------------------------- switch

    public void testAGroupOfLabelsIsOneBranch() {
        assertEquals(3.0, npath("""
                switch (n) {
                    case 1: case 2: x(); break;
                    case 3: y(); break;
                    default: x();
                }
                return 0;"""));
    }

    // two groups, plus the path where no case matches
    public void testASwitchStatementWithoutDefaultHasTheNoMatchPath() {
        assertEquals(3.0, npath("switch (n) { case 1 -> x(); case 2 -> y(); } return 0;"));
    }

    // the branches of a group multiply inside it and add in the switch: (2) + 1 + 1
    public void testTheStatementsOfAGroupMultiply() {
        assertEquals(4.0, npath("""
                switch (n) {
                    case 1: if (a > 0) x(); break;
                    case 2: y(); break;
                    default: break;
                }
                return 0;"""));
    }

    // a switch expression is exhaustive: no extra path; the guard adds its own: (1 + 1) + 1 + 1
    public void testAGuardAddsAPathAndASwitchExpressionNone() {
        assertEquals(2.0, npath("return switch (n) { case 1 -> 10; default -> 20; };"));
        assertEquals(4.0, npath("""
                switch (o) {
                    case String s when s.isEmpty() -> x();
                    case String s -> y();
                    default -> x();
                }
                return 0;"""));
    }

    public void testAnEnhancedSwitchStatementIsExhaustive() {
        assertEquals(2.0, npath("switch (o) { case String s -> x(); case Object other -> y(); } return 0;"));
    }

    // a large generated switch, whose values were worked out from the rules and must not change with the way the
    // children of a node are looked up: groups of one `if` (2 paths), of two labels (1) and falling through (1), and
    // the default group (1)
    public void testALargeSwitchWithGroupsAndFallThrough() {
        final StringBuilder body = new StringBuilder("switch (n) {\n");
        for (int i = 0; i < 300; i++) {
            switch (i % 3) {
                case 0 -> body.append("case ").append(i).append(": if (a > 0) x(); break;\n");
                case 1 -> body.append("case ").append(i).append(": case ").append(i + 1000).append(": x(); break;\n");
                default -> body.append("case ").append(i).append(": y();\n");
            }
        }
        body.append("default: x();\n}\nreturn 0;");
        assertEquals(100 * 2 + 100 + 100 + 1.0, npath(body.toString()));
    }

    // arrow rules with patterns and guards (all guarded, so that none dominates the next): the guard of a rule adds
    // its own paths to the body's: 1 + 1, 2 + 2, 1 + 1
    public void testALargeSwitchOfPatternsWithGuards() {
        final StringBuilder body = new StringBuilder("switch (o) {\n");
        for (int i = 0; i < 100; i++) {
            body.append("case Integer i when i > ").append(i).append(" -> x();\n");
            body.append("case String s when s.isEmpty() && n > ").append(i).append(" -> { if (a > 0) x(); }\n");
            body.append("case Long l when l > ").append(i).append(" -> y();\n");
        }
        body.append("default -> x();\n}\nreturn 0;");
        assertEquals(100 * 2 + 100 * 4 + 100 * 2 + 1.0, npath(body.toString()));
    }

    // the operands of a chain add one path each: 199 for the condition of the if, then 1 + 1
    public void testALongChainOfOperandsAddsEachOne() {
        final StringBuilder body = new StringBuilder("if (n > 0");
        for (int i = 1; i < 200; i++) {
            body.append(" && n != ").append(i);
        }
        body.append(") x(); return 0;");
        assertEquals(199 + 1 + 1.0, npath(body.toString()));
    }

    // ---------------------------------------------------------------- try

    // (1 + 1 + 1) × 2
    public void testCatchesAddAndFinallyMultiplies() {
        assertEquals(6.0, npath("""
                try { x(); } catch (IllegalStateException e) { y(); } catch (RuntimeException e) { x(); }
                finally { if (a > 0) y(); }
                return 0;"""));
    }

    // ---------------------------------------------------------------- nested code

    public void testALambdaCountsWhereItIsWritten() {
        assertEquals(4.0, npath("Runnable r = () -> { if (a > 0) x(); }; if (b > 0) y(); return 0;"));
    }

    public void testAnAnonymousClassCountsWhereItIsWritten() {
        assertEquals(2.0, npath("Runnable r = new Runnable() { public void run() { if (a > 0) x(); } }; return 0;"));
    }

    // ---------------------------------------------------------------- saturation

    public void testThePathsSaturateAtTenToTheNinth() {
        assertEquals(536_870_912.0, npath("if (a > 0) x();".repeat(29) + " return 0;"));
        assertEquals(1e9, npath("if (a > 0) x();".repeat(30) + " return 0;"));
        assertEquals(1e9, npath("if (a > 0) x();".repeat(200) + " return 0;"));
    }

    public void testADeepNestingDoesNotOverflowTheStack() {
        final String body = "if (a > 0) {".repeat(1000) + "x();" + "}".repeat(1000) + " return 0;";
        assertEquals(1001.0, npath(body));
    }

    // ---------------------------------------------------------------- the method and the class

    public void testAnAbstractMethodHasNoValue() {
        final Map<String, Double> values = calculate(MethodMetrics.NPATH_COMPLEXITY,
                "abstract class A { abstract void m(); void n() { } }");
        assertFalse(values.toString(), values.containsKey("A.m"));
        assertEquals(1.0, values.get("A.n"));
    }

    public void testTheClassHasTheHighestOfItsMethods() {
        final Map<String, Double> values = calculate(ClassMetrics.MAXIMUM_NPATH_COMPLEXITY,
                """
                abstract class A {
                    int a;
                    A() { if (a > 0) a = 1; }
                    void two() { if (a > 0) a++; if (a > 1) a--; if (a > 2) a = 0; }
                    void one() { }
                    abstract void none();
                }
                """,
                "interface I { default void d() { if (true) { } } }",
                "abstract class Empty { abstract void none(); }");
        assertEquals(values.toString(), 8.0, values.get("A"));
        assertFalse(values.toString(), values.containsKey("I"));
        assertFalse(values.toString(), values.containsKey("Empty"));
    }
}
