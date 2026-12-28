package stau.metro.metrics.methods;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementFinder;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.IdeaTestUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricDefinition;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.ModernFixture;
import stau.metro.testutil.RecordingResultSink;

import java.util.List;
import java.util.Map;

public class MethodMetricValuesTest extends MetricTestCase {

    public void testHalsteadCountsPolyadicAndAssignmentOperators() {
        // operators: void, =, +, +   operands: f, f, f, f
        final Map<String, Double> values = calculate(MethodMetrics.HALSTEAD_LENGTH,
                """
                class A {
                    int f;
                    void m() { f = f + f + f; }
                }
                """);
        assertEquals(8.0, values.get("A.m"));
    }

    public void testHalsteadCountsConstantExpressionsAndLiteralKeywordsOnce() {
        // m: operators int, return; operand "MAX + 1" (folded, so neither MAX nor + count again)
        // n: operators boolean, return; operand true (not also an operator)
        final Map<String, Double> values = calculate(MethodMetrics.HALSTEAD_LENGTH,
                """
                class A {
                    static final int MAX = 1;
                    int m() { return MAX + 1; }
                    boolean n() { return true; }
                }
                """);
        assertEquals(3.0, values.get("A.m"));
        assertEquals(3.0, values.get("A.n"));
    }

    public void testHalsteadCountsAQualifiedNameAsOneOperand() {
        // operators: int, return   operands: next.next.value (not also next.next and next)
        final Map<String, Double> values = calculate(MethodMetrics.HALSTEAD_LENGTH,
                """
                class A {
                    A next;
                    int value;
                    int m() { return next.next.value; }
                }
                """);
        assertEquals(3.0, values.get("A.m"));
    }

    public void testHalsteadTellsOperandsApartByTheirTextWithoutLayout() {
        // operators: int, =, return, +   operands: a, b, MAX+1, next.next.value (spaces, line breaks and comments
        // aside, the two constants and the two qualified names are the same)
        final Map<String, Double> values = calculate(MethodMetrics.HALSTEAD_VOCABULARY,
                """
                class A {
                    static final int MAX = 1;
                    A next;
                    int value;
                    int m() {
                        int a = MAX + 1;
                        int b = MAX+1;
                        return next.next.value + next
                                .next /* the same */ . value;
                    }
                }
                """);
        assertEquals(8.0, values.get("A.m"));
    }

    public void testHalsteadVolumeOfEmptyVocabularyIsZero() {
        final Map<String, Double> values = calculate(MethodMetrics.HALSTEAD_VOLUME,
                """
                class A {
                    A() {}
                }
                """);
        assertEquals(0.0, values.get("A.A"));
    }

    public void testPrivateInterfaceMethodsAreMeasured() {
        final Map<String, Double> values = calculate(MethodMetrics.LINES_OF_CODE,
                """
                interface I {
                    private int helper() {
                        return 1;
                    }
                    int abstractOne();
                }
                """);
        assertEquals(3.0, values.get("I.helper"));
        // abstract methods have lines too, like their SLOC and CLOC
        assertEquals(1.0, values.get("I.abstractOne"));
    }

    public void testAbstractMethodsHaveLinesAndJavadocLines() {
        final List<PsiFile> files = addClasses(
                """
                interface Shape {
                    /** Area. */
                    double area();
                }
                """);
        assertEquals(2.0, calculate(MethodMetrics.LINES_OF_CODE, files).get("Shape.area"));
        assertEquals(1.0, calculate(MethodMetrics.JAVADOC_LINES_OF_CODE, files).get("Shape.area"));
    }

    public void testNestingDepthIgnoresTypeParameters() {
        final Map<String, Double> values = calculate(MethodMetrics.NESTING_DEPTH,
                "class A { <T> T generic(T t) { return t; } Object plain(Object t) { return t; } }");
        assertEquals(0.0, values.get("A.generic"));
        assertEquals(0.0, values.get("A.plain"));
    }

    public void testEssentialComplexityLooksIntoRulesLabelsAndCatchesInsideADecision() {
        final Map<String, Double> values = calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY,
                """
                class A {
                    int arrow(boolean a, int k) { if (a) { switch (k) { case 1 -> { return 1; } default -> { } } } return 0; }
                    int colon(boolean a, int k) { if (a) { switch (k) { case 1: return 1; default: } } return 0; }
                    int labeled(boolean a) { if (a) { out: while (a) { return 1; } } return 0; }
                    int unlabeled(boolean a) { if (a) { while (a) { return 1; } } return 0; }
                    int tryCatch() { try { return f(); } catch (RuntimeException e) { return -1; } }
                    int f() { return 0; }
                }
                """);
        // the if does not reduce, because its branch returns from inside a rule, a group or a labelled loop
        assertEquals(3.0, values.get("A.arrow"));
        assertEquals(3.0, values.get("A.colon"));
        assertEquals(3.0, values.get("A.labeled"));
        assertEquals(3.0, values.get("A.unlabeled"));
        // the catch returns: it does not reduce
        assertEquals(2.0, values.get("A.tryCatch"));
    }

    public void testAnnotationArgumentsAreNotExpressionsOrOperandsOfTheMethod() {
        final List<PsiFile> files = addClasses(
                """
                class T {
                    @interface V { int[] ints(); }
                    @V(ints = {1, 2, 3}) void annotated(int x) { }
                    void plain(int x) { }
                }
                """);
        final Map<String, Double> expressions = calculate(MethodMetrics.NUM_EXPRESSIONS, files);
        assertEquals(0.0, expressions.get("T.annotated"));
        assertEquals(0.0, expressions.get("T.plain"));
        final Map<String, Double> length = calculate(MethodMetrics.HALSTEAD_LENGTH, files);
        assertEquals(2.0, length.get("T.annotated"));
        assertEquals(2.0, length.get("T.plain"));
    }

    public void testNumExpressionsSkipsMethodNamesAndClassOrPackageReferences() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_EXPRESSIONS,
                """
                class A {
                    static int x;
                    static int twice(int v) { return v; }
                    int m(int a) { return twice(a) + A.x + A.twice(a); }
                    Object n() { return java.util.Collections.emptyList(); }
                }
                """);
        // the sum, the two calls, the two arguments and A.x
        assertEquals(6.0, values.get("A.m"));
        // the call alone
        assertEquals(1.0, values.get("A.n"));
    }

    public void testAConstructorReferenceIsAnExpressionWhateverItResolvesTo() {
        // a class without a written constructor, one with it, a qualified name and an array
        final Map<String, Double> values = calculate(MethodMetrics.NUM_EXPRESSIONS,
                "class Implicit { }",
                "class Written { Written() { } }",
                """
                class Refs {
                    java.util.function.Supplier<Object> implicit() { return Implicit::new; }
                    java.util.function.Supplier<Object> written() { return Written::new; }
                    java.util.function.Supplier<Object> qualified() { return java.lang.Object::new; }
                    java.util.function.IntFunction<int[]> array() { return int[]::new; }
                }
                """);
        for (final String method : List.of("implicit", "written", "qualified", "array")) {
            assertEquals(method, 1.0, values.get("Refs." + method));
        }
    }

    public void testHalsteadCountsTheInitializerOfADeclaration() {
        // operators: void, int, int, =   operands: x, a
        final Map<String, Double> values = calculate(MethodMetrics.HALSTEAD_LENGTH,
                """
                class A {
                    void initialized(int a) { int x = a; }
                    void assigned(int a) { int x; x = a; }
                }
                """);
        assertEquals(6.0, values.get("A.initialized"));
        assertEquals(6.0, values.get("A.assigned"));
    }

    public void testNumExpressionsCountsTheConstantThatAChainStartsWithOnce() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_EXPRESSIONS,
                """
                class A {
                    long before(long a) { return 60 * 1000 * a; }
                    long after(long a) { return a * 60 * 1000; }
                    String cast() { return (String) null; }
                }
                """);
        // the product, 60 * 1000 and a: the product is (60 * 1000) * a
        assertEquals(3.0, values.get("A.before"));
        // the product, a, 60 and 1000: it is (a * 60) * 1000
        assertEquals(4.0, values.get("A.after"));
        // the cast and null, which is not a constant
        assertEquals(2.0, values.get("A.cast"));
    }

    public void testHalsteadCountsCallsOfOverloadsThatDifferOnlyInThePackageOfATypeAsTwoOperators() {
        final Map<String, Double> values = calculate(MethodMetrics.HALSTEAD_VOCABULARY,
                "package a; public class X {}",
                "package b; public class X {}",
                "class A { void m(a.X x) {} void m(b.X x) {} void n(a.X p, b.X q) { m(p); m(q); } }");
        // operators: void and the calls of the two m   operands: p, q
        assertEquals(5.0, values.get("A.n"));
    }

    public void testCyclicConstantsAreNotCompileTimeConstants() {
        final List<PsiFile> files = addClasses(
                "class Foo { static final int A = Foo.B + 1; static final int B = Foo.A + 1; int m() { return A; } }");
        assertEquals(1.0, calculate(MethodMetrics.NUM_EXPRESSIONS, files).get("Foo.m"));
        // operators: int, return   operand: A
        assertEquals(3.0, calculate(MethodMetrics.HALSTEAD_LENGTH, files).get("Foo.m"));
    }

    public void testReturnPointsOfAnExhaustivePatternSwitch() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS,
                """
                class R {
                    sealed interface S permits A1, B1 {}
                    record A1() implements S {}
                    record B1() implements S {}
                    void sealedSwitch(S s) { switch (s) { case A1 a -> { return; } case B1 b -> { return; } } }
                    void twoReturns(boolean x) { if (x) { return; } return; }
                }
                """);
        assertEquals(2.0, values.get("R.sealedSwitch"));
        assertEquals(2.0, values.get("R.twoReturns"));
    }

    public void testReturnPointsOfADoWhileLeftByAContinue() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS,
                """
                class A {
                    void m(boolean c, boolean x) { do { if (c) continue; return; } while (x); }
                    void forever(boolean c) { do { if (c) continue; return; } while (true); }
                }
                """);
        // the continue reaches the condition, which may be false: the return and the implicit one at the end
        assertEquals(2.0, values.get("A.m"));
        // with a condition that is always true, the loop never completes: only the return
        assertEquals(1.0, values.get("A.forever"));
    }

    public void testRelativeLinesOfCodeDividesByTheLinesOfTheClassWithoutItsNestedClasses() {
        final Map<String, Double> values = calculate(MethodMetrics.RELATIVE_LINES_OF_CODE,
                """
                class A {
                    void m() {
                    }
                    static class B {
                        void n() {}
                    }
                }
                """);
        // A has 7 lines, 3 of them in B: its LOC is 4
        assertEquals(2.0 / 4.0, values.get("A.m"), EPS);
        assertEquals(1.0 / 3.0, values.get("A.B.n"), EPS);
    }

    public void testQcpNestingIgnoresTheBlockOfAClassicCaseGroup() {
        final List<PsiFile> files = addClasses(
                """
                class B {
                    void a() {}
                    void braced(int k) { switch (k) { case 1: { a(); } } }
                    void plain(int k) { switch (k) { case 1: a(); } }
                }
                """);
        final Map<String, Double> maintainability = calculate(MethodMetrics.QCP_MAINTAINABILITY, files);
        assertEquals(maintainability.get("B.plain"), maintainability.get("B.braced"));
        final Map<String, Double> reliability = calculate(MethodMetrics.QCP_RELIABILITY, files);
        assertEquals(reliability.get("B.plain"), reliability.get("B.braced"));
    }

    public void testNumImplementationsSkipsMethodsOfLocalClasses() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_IMPLEMENTATIONS,
                "class A { void m() { interface LocalShape { double area(); } } }");
        assertTrue(values.toString(), values.isEmpty());
    }

    public void testAnExceptionInsideAMethodDoesNotShiftTheCountersOfTheNextFiles() {
        final List<PsiFile> files = addClasses(
                "class A { int m() { return Missing.k; } }",
                "class B { int n(int b) { return b + 1; } }");
        final double expected = calculate(MethodMetrics.NUM_EXPRESSIONS, List.of(files.get(1))).get("B.n");
        final RecordingResultSink sink = new RecordingResultSink();
        final MetricPass pass = MetricPass.of(MethodMetrics.NUM_EXPRESSIONS);
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        pass.prepare(context);
        pass.begin(sink, context);
        // looking up the class Missing, inside the body of A.m, cancels the indicator: the next check throws halfway
        // through the method
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        PsiElementFinder.EP.getPoint(getProject()).registerExtension(new PsiElementFinder() {
            @Override
            public PsiClass findClass(@NotNull String qualifiedName, @NotNull GlobalSearchScope scope) {
                indicator.cancel();
                return null;
            }

            @Override
            public PsiClass @NotNull [] findClasses(@NotNull String qualifiedName, @NotNull GlobalSearchScope scope) {
                indicator.cancel();
                return PsiClass.EMPTY_ARRAY;
            }
        }, getTestRootDisposable());
        try {
            final PsiFile a = files.get(0);
            ProgressManager.getInstance().runProcess(() -> pass.processFile(a, FileElements.of(a)), indicator);
            fail("the visit of A should have thrown");
        } catch (ProcessCanceledException cancelled) {
            // the run goes on with the next file
        }
        pass.processFile(files.get(1), FileElements.of(files.get(1)));
        pass.end();
        assertEquals(Map.of("B.n", expected), sink.getValues());
    }


    public void testTodoInJavadocBelongsToItsMethod() {
        final Map<String, Double> values = calculate(MethodMetrics.TODO_COMMENT_COUNT,
                """
                class A {
                    /** TODO */
                    void m() {
                    }
                    void n() {
                        // TODO second
                    }
                }
                """);
        assertEquals(1.0, values.get("A.m"));
        assertEquals(1.0, values.get("A.n"));
    }

    public void testOnlyNullLiteralsCountAsNullChecks() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_NULL_CHECKS,
                """
                class A {
                    boolean m(Object o, int i) {
                        return o == null || i == 99999999999;
                    }
                }
                """);
        assertEquals(1.0, values.get("A.m"));
    }

    public void testQcpMetricsCountCasesOfSwitchExpressions() {
        // decision points: 1 + 2 non-default rules; executable statements: return + 3 rule bodies;
        // control statements: the switch expression + 3 rules = 4; nesting depth 1
        final List<PsiFile> files = List.of(myFixture.addClass(
                """
                class A {
                    int m(int x) {
                        return switch (x) {
                            case 1 -> 10;
                            case 2 -> 20;
                            default -> 0;
                        };
                    }
                }
                """).getContainingFile());
        final double difficulty = calculate(MethodMetrics.HALSTEAD_DIFFICULTY, files).get("A.m");
        final double length = calculate(MethodMetrics.HALSTEAD_LENGTH, files).get("A.m");
        assertEquals(difficulty + 4 + 4 + 2 * 3, calculate(MethodMetrics.QCP_CORRECTNESS, files).get("A.m"), 1.0e-9);
        assertEquals(3 * length + 4 + 4 + 1 + 2 * 3, calculate(MethodMetrics.QCP_MAINTAINABILITY, files).get("A.m"), 1.0e-9);
        assertEquals(length + 2 * 1 + 3 * 3 + 4 + 4, calculate(MethodMetrics.QCP_RELIABILITY, files).get("A.m"), 1.0e-9);
    }

    public void testCyclomaticComplexityOfDefaultsAndGuards() {
        final Map<String, Double> values = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                """
                class A {
                    int nullOrDefault(Object o) {
                        return switch (o) {
                            case null, default -> 0;
                        };
                    }
                    int defaultFirst(int x) {
                        switch (x) {
                            default: return 0;
                            case 1: return 1;
                        }
                    }
                    int guarded(Object o) {
                        return switch (o) {
                            case String s when s.isEmpty() -> 1;
                            case String s -> 2;
                            default -> 0;
                        };
                    }
                }
                """);
        assertEquals(1.0, values.get("A.nullOrDefault"));
        assertEquals(2.0, values.get("A.defaultFirst"));
        assertEquals(4.0, values.get("A.guarded"));
    }

    public void testAnExhaustiveSwitchWithoutDefaultCountsAsTheChainOfIfItReplaces() {
        // the last group of a switch that the compiler requires to be exhaustive is the default: over an enum of three
        // constants, 2 decisions, as the if and the else if of the chain and the Kotlin when without else
        final Map<String, Double> values = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                """
                class A {
                    enum Color { RED, GREEN, BLUE }
                    sealed interface Shape permits Square, Circle {}
                    record Square(int side) implements Shape {}
                    record Circle() implements Shape {}
                    int expression(Color c) {
                        return switch (c) { case RED -> 1; case GREEN -> 2; case BLUE -> 3; };
                    }
                    int grouped(Color c) { return switch (c) { case RED, GREEN -> 1; case BLUE -> 2; }; }
                    int yielding(Color c) {
                        return switch (c) { case RED: yield 1; case GREEN: yield 2; case BLUE: yield 3; };
                    }
                    int withDefault(Color c) { return switch (c) { case RED -> 1; case GREEN -> 2; default -> 3; }; }
                    int chain(Color c) {
                        if (c == Color.RED) return 1; else if (c == Color.GREEN) return 2; else return 3;
                    }
                    int sealed(Shape s) { return switch (s) { case Square q -> 1; case Circle r -> 2; }; }
                    void statement(Shape s) { switch (s) { case Square q -> a(); case Circle r -> a(); } }
                    void colon(Shape s) { switch (s) { case Square q: a(); break; case Circle r: a(); } }
                    int guarded(Shape s) {
                        return switch (s) {
                            case Square q when q.side() > 0 -> 1; case Square q -> 2; case Circle r -> 3;
                        };
                    }
                    void a() {}
                }
                """);
        assertEquals(3.0, values.get("A.expression"));
        assertEquals(2.0, values.get("A.grouped"));
        assertEquals(3.0, values.get("A.yielding"));
        assertEquals(3.0, values.get("A.withDefault"));
        assertEquals(3.0, values.get("A.chain"));
        assertEquals(2.0, values.get("A.sealed"));
        assertEquals(2.0, values.get("A.statement"));
        assertEquals(2.0, values.get("A.colon"));
        // the guarded group and its guard, and the unguarded one of Square: Circle is the default
        assertEquals(4.0, values.get("A.guarded"));
    }

    public void testASwitchStatementOverATypeThatDoesNotResolveIsNotTakenAsExhaustive() {
        // Color comes from a library missing from the classpath: it may be an enum, whose switch statement need not be
        // exhaustive, so its last group still counts and a path leaves it; a switch expression must be exhaustive
        // whatever its type
        final List<PsiFile> files = addClasses("""
                class A {
                    void colon(Color c) { switch (c) { case RED: a(); break; case GREEN: a(); } }
                    void rules(Color c) { switch (c) { case RED -> a(); case GREEN -> a(); } }
                    int expression(Color c) { return switch (c) { case RED -> 1; case GREEN -> 2; }; }
                    void returning(Color c) { switch (c) { case RED: return; case GREEN: return; } }
                    void a() {}
                }
                """);
        // the two return statements and the implicit return after the switch
        assertEquals(3.0, calculate(MethodMetrics.NUM_RETURN_POINTS, files).get("A.returning"));
        final Map<String, Double> cyclomatic = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, files);
        assertEquals(3.0, cyclomatic.get("A.colon"));
        assertEquals(3.0, cyclomatic.get("A.rules"));
        assertEquals(2.0, cyclomatic.get("A.expression"));
        final Map<String, Double> npath = calculate(MethodMetrics.NPATH_COMPLEXITY, files);
        assertEquals(3.0, npath.get("A.colon"));
        assertEquals(3.0, npath.get("A.rules"));
        assertEquals(2.0, npath.get("A.expression"));
    }

    public void testAnExhaustiveSwitchHasNoMoreDecisionsThanPaths() {
        // an enum of two constants, a sealed type of two classes and a type with an unconditional pattern: 2 paths and
        // 1 decision each, so the cyclomatic complexity no longer passes the NPath complexity
        final List<PsiFile> files = addClasses("""
                class B {
                    enum Color { RED, GREEN }
                    sealed interface Shape permits Square, Circle {}
                    record Square() implements Shape {}
                    record Circle() implements Shape {}
                    int color(Color color) { return switch (color) { case RED -> 1; case GREEN -> 2; }; }
                    void shape(Shape s) { switch (s) { case Square q -> a(); case Circle r -> a(); } }
                    int any(Object o) { return switch (o) { case String s -> 1; case Object x -> 2; }; }
                    void a() {}
                }
                """);
        final Map<String, Double> cyclomatic = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, files);
        final Map<String, Double> npath = calculate(MethodMetrics.NPATH_COMPLEXITY, files);
        for (final String method : List.of("B.color", "B.shape", "B.any")) {
            assertEquals(method, 2.0, cyclomatic.get(method));
            assertEquals(method, 2.0, npath.get(method));
        }
    }

    public void testAnUnconditionalPatternIsTheDefault() {
        final Map<String, Double> values = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                """
                class A {
                    int unconditional(Object o) {
                        return switch (o) { case String s -> 1; case Integer i -> 2; case Object x -> 3; };
                    }
                    int withDefault(Object o) {
                        return switch (o) { case String s -> 1; case Integer i -> 2; default -> 3; };
                    }
                    int supertype(String s) { return switch (s) { case CharSequence c -> 1; }; }
                    int nullAfter(Object o) { return switch (o) { case Object x -> 1; case null -> 0; }; }
                    int nullBefore(Object o) { return switch (o) { case null -> 0; case Object x -> 1; }; }
                    int guarded(Object o) {
                        return switch (o) { case Object x when x.hashCode() > 0 -> 1; default -> 0; };
                    }
                }
                """);
        assertEquals(3.0, values.get("A.unconditional"));
        assertEquals(3.0, values.get("A.withDefault"));
        assertEquals(1.0, values.get("A.supertype"));
        assertEquals(2.0, values.get("A.nullAfter"));
        assertEquals(2.0, values.get("A.nullBefore"));
        // a guard makes the pattern conditional: its group and its guard are decisions
        assertEquals(3.0, values.get("A.guarded"));
    }

    public void testAnUnconditionalPrimitivePatternIsTheDefault() {
        // primitive types in patterns (JEP 455, 488 and 507) are a preview feature: they only parse at a preview level
        IdeaTestUtil.setModuleLanguageLevel(getModule(), LanguageLevel.JDK_25_PREVIEW);
        final Map<String, Double> values;
        try {
            values = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                    """
                    class A {
                        int same(int i) { return switch (i) { case 0 -> 1; case int n -> 2; }; }
                        int widening(int i) { return switch (i) { case 0 -> 1; case long l -> 2; }; }
                        int boxed(int i) { return switch (i) { case 0 -> 1; case Integer n -> 2; }; }
                        int object(int i) { return switch (i) { case 0 -> 1; case Object o -> 2; }; }
                        int narrowing(int i) { return switch (i) { case byte b -> 1; case int n -> 2; }; }
                        int guarded(int i) { return switch (i) { case int n when n > 0 -> 1; default -> 2; }; }
                        int shorts(short s) { return switch (s) { case 0 -> 1; case int n -> 2; }; }
                    }
                    """);
        } finally {
            IdeaTestUtil.setModuleLanguageLevel(getModule(), LanguageLevel.JDK_21);
        }
        assertEquals(2.0, values.get("A.same"));
        assertEquals(2.0, values.get("A.widening"));
        assertEquals(2.0, values.get("A.boxed"));
        assertEquals(2.0, values.get("A.object"));
        // case byte b does not cover every int, so it is a decision; case int n after it is the default
        assertEquals(2.0, values.get("A.narrowing"));
        // a guard makes the pattern conditional: its group and its guard are decisions
        assertEquals(3.0, values.get("A.guarded"));
        assertEquals(2.0, values.get("A.shorts"));
    }

    public void testASwitchThatMayMatchNoCaseDecidesEveryGroup() {
        // a legacy switch statement over an enum is not exhaustive: when no case matches, it does nothing
        final Map<String, Double> values = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                """
                class A {
                    enum Color { RED, GREEN, BLUE }
                    void arrow(Color c) { switch (c) { case RED -> a(); case GREEN -> a(); case BLUE -> a(); } }
                    void colon(Color c) {
                        switch (c) { case RED: a(); break; case GREEN: a(); break; case BLUE: a(); }
                    }
                    void a() {}
                }
                """);
        assertEquals(4.0, values.get("A.arrow"));
        assertEquals(4.0, values.get("A.colon"));
    }

    public void testTheLastGroupOfAnExhaustiveSwitchIsNotADecisionOfEvOrIv() {
        final List<PsiFile> files = addClasses("""
                class A {
                    sealed interface Shape permits Square, Circle {}
                    record Square() implements Shape {}
                    record Circle() implements Shape {}
                    int returns(Shape s) { switch (s) { case Square q -> { return 1; } case Circle r -> { return 2; } } }
                    void calls(Shape s) { switch (s) { case Square q -> a(); case Circle r -> a(); } }
                    void a() {}
                }
                """);
        assertEquals(2.0, calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, files).get("A.returns"));
        assertEquals(2.0, calculate(MethodMetrics.DESIGN_COMPLEXITY, files).get("A.calls"));
    }

    public void testCommentLinesCountEveryLineOfJavadocWithTags() {
        final List<PsiFile> files = List.of(myFixture.addClass(
                """
                class A {
                    /**
                     * Does it.
                     *
                     * @param x the x
                     * @return the x
                     */
                    int m(int x) {
                        return x; // trailing
                    }
                }
                """).getContainingFile());
        assertEquals(7.0, calculate(MethodMetrics.COMMENT_LINES_OF_CODE, files).get("A.m"));
        assertEquals(7.0, calculate(stau.metro.metrics.classes.ClassMetrics.COMMENT_LINES_OF_CODE, files)
                .get("A"));
    }

    public void testCommentRatioUsesLinesOfOuterMethodAroundAnonymousClass() {
        final Map<String, Double> values = calculate(MethodMetrics.COMMENT_RATIO,
                """
                class A {
                    void m() {
                        // one
                        Runnable r = new Runnable() {
                            public void run() {
                            }
                        };
                    }
                }
                """);
        assertEquals(1.0 / 7.0, values.get("A.m"), 1.0e-9);
    }

    public void testReturnPointsIgnoreLambdasAndAnonymousClasses() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS,
                """
                class A {
                    int m(java.util.List<Integer> list) {
                        list.stream().map(x -> { if (x > 0) return 1; return 2; }).count();
                        Runnable r = new Runnable() {
                            public void run() { return; }
                        };
                        return 0;
                    }
                }
                """);
        assertEquals(1.0, values.get("A.m"));
    }

    public void testReturnPointsOfSwitchAsLastStatement() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS,
                """
                class A {
                    void empty(int x) {
                        switch (x) { }
                    }
                    void rules(int x) {
                        switch (x) {
                            case 1 -> { return; }
                            default -> throw new IllegalStateException();
                        }
                    }
                    void rulesWithoutDefault(int x) {
                        switch (x) {
                            case 1 -> { return; }
                        }
                    }
                    void labelsWithoutDefault(int x) {
                        switch (x) {
                            case 1:
                                return;
                        }
                    }
                }
                """);
        assertEquals(1.0, values.get("A.empty"));
        assertEquals(1.0, values.get("A.rules"));
        assertEquals(2.0, values.get("A.rulesWithoutDefault"));
        assertEquals(2.0, values.get("A.labelsWithoutDefault"));
    }

    public void testNestingDepthCountsBodiesWithOrWithoutBraces() {
        final Map<String, Double> values = calculate(MethodMetrics.NESTING_DEPTH,
                """
                class A {
                    boolean p, q; void x() {}
                    void unbraced() { if (p) for (;;) while (q) x(); }
                    void braced() { if (p) { for (;;) { while (q) { x(); } } } }
                    void rule(int k) { switch (k) { case 1 -> { if (p) { x(); } } default -> {} } }
                    void label(int k) { switch (k) { case 1: if (p) { x(); } } }
                    void labelBraced(int k) { switch (k) { case 1: { if (p) { x(); } } } }
                    void elseIf() { if (p) { x(); } else if (q) { x(); } }
                    void lambda() { Runnable r = () -> x(); }
                    void anonymous() { Runnable r = new Runnable() { public void run() { x(); } }; }
                }
                """);
        assertEquals(3.0, values.get("A.unbraced"));
        assertEquals(3.0, values.get("A.braced"));
        assertEquals(2.0, values.get("A.rule"));
        assertEquals(2.0, values.get("A.label"));
        // a classic case group written with braces is the same as without: the block adds no level
        assertEquals(2.0, values.get("A.labelBraced"));
        assertEquals(1.0, values.get("A.elseIf"));
        assertEquals(1.0, values.get("A.lambda"));
        assertEquals(1.0, values.get("A.anonymous"));
    }

    public void testControlStatementsRecogniseSwitchExpressionsRulesAndYield() {
        final List<PsiFile> files = List.of(myFixture.addClass(
                """
                class A {
                    int classic(int x) { switch (x) { case 1: return 10; case 2: return 20; default: return 0; } }
                    int modern(int x) { return switch (x) { case 1 -> 10; case 2 -> 20; default -> 0; }; }
                    int yielding(int x) { return switch (x) { case 1: yield 10; default: yield 0; }; }
                    void rules(int x) { switch (x) { case 1 -> a(); default -> { a(); } } }
                    void a() {}
                }
                """).getContainingFile());
        final Map<String, Double> ncs = calculate(MethodMetrics.NUM_CONTROL_STATEMENTS, files);
        assertEquals(4.0, ncs.get("A.classic"));
        assertEquals(4.0, ncs.get("A.modern"));
        assertEquals(5.0, ncs.get("A.yielding"));
        assertEquals(3.0, ncs.get("A.rules"));
        assertEquals(0.0, ncs.get("A.a"));
        final Map<String, Double> cd = calculate(MethodMetrics.CONTROL_DENSITY, files);
        assertEquals(4.0 / 7, cd.get("A.classic"), 1.0e-9);
        assertEquals(4.0 / 8, cd.get("A.modern"), 1.0e-9);
        assertEquals(5.0 / 6, cd.get("A.yielding"), 1.0e-9);
        assertEquals(3.0 / 5, cd.get("A.rules"), 1.0e-9);
        assertEquals(0.0, cd.get("A.a"), 1.0e-9);
    }

    public void testControlDensityNeverExceedsOneWithNestedSwitchExpressions() {
        final Map<String, Double> cd = calculate(MethodMetrics.CONTROL_DENSITY,
                """
                class A {
                    int nested(int a, int b) { return switch (a) { default: yield switch (b) { default: yield 0; }; }; }
                    void inCondition(int a) { if (switch (a) { default -> { yield true; } }) {} }
                }
                """);
        // statements: return, 2 labels, 2 yields + 2 switch expressions = 7; control items: 2 + 2 + 2 = 6
        assertEquals(6.0 / 7, cd.get("A.nested"), 1.0e-9);
        // statements: if, rule, yield + 1 switch expression = 4; control items: if, switch, rule, yield = 4
        assertEquals(4.0 / 4, cd.get("A.inCondition"), 1.0e-9);
    }

    public void testQcpNestingIgnoresTheBlockOfACaseRule() {
        final List<PsiFile> files = List.of(myFixture.addClass(
                """
                class B {
                    void a() {}
                    void r(int k, boolean p) { switch (k) { case 1 -> { if (p) a(); } default -> {} } }
                }
                """).getContainingFile());
        final double length = calculate(MethodMetrics.HALSTEAD_LENGTH, files).get("B.r");
        final double cc = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, files).get("B.r");
        // exec: a() = 1; control: switch + 2 rules + if = 4; nesting: switch + if = 2; no branch statements
        assertEquals(3 * length + 1 + 4 + 2 + 2 * cc, calculate(MethodMetrics.QCP_MAINTAINABILITY, files).get("B.r"), 1.0e-9);
    }

    public void testNestingDepthOfANativeMethodIsZero() {
        final Map<String, Double> values = calculate(MethodMetrics.NESTING_DEPTH,
                """
                abstract class A {
                    native void n();
                    void m() {}
                    abstract void a();
                }
                """);
        assertEquals(0.0, values.get("A.n"));
        assertEquals(0.0, values.get("A.m"));
        // an abstract method still has no value
        assertFalse(values.containsKey("A.a"));
    }

    public void testCognitiveComplexitySkipsMethodsOfAnonymousClasses() {
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                """
                class A {
                    void m(boolean b) {
                        Runnable r = new Runnable() {
                            public void run() { if (b) {} }
                        };
                    }
                }
                """);
        assertEquals(java.util.Set.of("A.m"), values.keySet());
    }

    public void testEssentialAndDesignComplexityCountLabelGroupsLikeArrowRules() {
        final String source = """
                class A {
                    int e(int k) { switch (k) { case 1: log(); return 1; default: return 0; } }
                    int f(int k) { switch (k) { case 1 -> { log(); return 1; } default -> { return 0; } } }
                    void d(int k) { switch (k) { case 1: foo(); break; default: } }
                    void g(int k) { switch (k) { case 1 -> { foo(); } default -> {} } }
                    void log() {}
                    void foo() {}
                }
                """;
        final List<PsiFile> files = List.of(myFixture.addClass(source).getContainingFile());
        final Map<String, Double> essential = calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, files);
        assertEquals(2.0, essential.get("A.e"));
        assertEquals(2.0, essential.get("A.f"));
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, files);
        assertEquals(2.0, design.get("A.d"));
        assertEquals(2.0, design.get("A.g"));
        final Map<String, Double> cyclomatic = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, files);
        assertEquals(cyclomatic.get("A.f"), cyclomatic.get("A.e"));
        assertEquals(cyclomatic.get("A.g"), cyclomatic.get("A.d"));
    }

    public void testDesignComplexitySeparatesConditionFromBranchAndCountsNewAndMethodReferences() {
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, List.of(myFixture.addClass("""
                import java.util.function.*;
                class A {
                    boolean b; int x; boolean isA() { return true; } boolean isB() { return true; }
                    void condition() { if (isA() && b) { x = 1; } }
                    void operand() { if (b && isB()) { x = 1; } }
                    void creation(boolean p) { if (p) { new StringBuilder(); } }
                    void reference(boolean p) { Runnable r; if (p) { r = this::condition; } }
                    void array(boolean p) { int[] a; if (p) { a = new int[3]; } }
                    void arrayConstructor(boolean p) { IntFunction<int[]> f; if (p) { f = int[]::new; } }
                    void constructorReference(boolean p) { Supplier<A> f; if (p) { f = A::new; } }
                    void nested(boolean p) { if (b && (b || isB())) { x = 1; } }
                    void chain() { if (b && b && isB()) { x = 1; } }
                    void negation() { if (b && !isB()) { x = 1; } }
                    void anonymous(boolean p) { Runnable r; if (p) { r = new Runnable() { public void run() { } }; } }
                }
                """).getContainingFile()));
        assertEquals(1.0, design.get("A.condition"));
        assertEquals(2.0, design.get("A.operand"));
        assertEquals(2.0, design.get("A.creation"));
        assertEquals(2.0, design.get("A.reference"));
        assertEquals(1.0, design.get("A.array"));
        // int[]::new creates an array like new int[3]: it is not a call
        assertEquals(1.0, design.get("A.arrayConstructor"));
        // A::new is a call to a constructor: the if and the branch count
        assertEquals(2.0, design.get("A.constructorReference"));
        // && has an operand that calls (the parenthesized ||), and so does that ||: two decisions that do not reduce,
        // the if reduces: 1 + 2 = 3
        assertEquals(3.0, design.get("A.nested"));
        // a chain of && counts all its n - 1 = 2 decisions when any operand after the first calls: 1 + 2 = 3
        assertEquals(3.0, design.get("A.chain"));
        // the call under the negation is still a call in the operand: 1 + 1 = 2
        assertEquals(2.0, design.get("A.negation"));
        // new Runnable() {...} is one call; the methods of the anonymous class are rows of their own
        assertEquals(2.0, design.get("A.anonymous"));
    }

    public void testMethodCallsAndDesignComplexityDefineACallDifferently() {
        final List<PsiFile> files = addClasses("""
                import java.util.List;
                import java.util.function.Predicate;
                class A {
                    boolean ok(String s) { return true; }
                    void any(List<String> list) { if (list.stream().anyMatch(this::ok)) { } }
                    void passes(boolean p) { Predicate<String> f; if (p) { f = this::ok; } }
                }
                """);
        final Map<String, Double> calls = calculate(MethodMetrics.NUM_METHOD_CALLS, files);
        // method.calls counts call sites: stream() and anyMatch(), not the method reference
        assertEquals(2.0, calls.get("A.any"));
        assertEquals(0.0, calls.get("A.passes"));
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, files);
        // iv(G) treats the method reference as a call: the if whose branch holds it does not reduce
        assertEquals(1.0, design.get("A.any"));
        assertEquals(2.0, design.get("A.passes"));
    }

    // ---- Values on the modern Java fixture (records, enum constant bodies, anonymous classes, modern switches) ----

    private static final double EPS = 1.0e-9;

    private List<PsiFile> modernFiles() {
        return List.of(myFixture.addClass(ModernFixture.SOURCE).getContainingFile());
    }

    private static void assertModern(Map<String, Double> values, Map<String, Double> expected) {
        // The anonymous class of the field initializer is the third anonymous class of the file (the two enum
        // constant bodies come first), so ClassUtil.formatClassName names it Modern$3.
        assertEquals(expected.keySet(), values.keySet());
        for (Map.Entry<String, Double> entry : expected.entrySet()) {
            assertEquals(entry.getKey(), entry.getValue(), values.get(entry.getKey()), EPS);
        }
    }

    public void testModernNestingDepth() {
        assertModern(calculate(MethodMetrics.NESTING_DEPTH, modernFiles()), Map.of(
                "Modern.Point.sum", 0.0, "Modern.Op$1.apply", 0.0, "Modern.Op$2.apply", 1.0, "Modern$3.run", 2.0,
                "Modern.ready", 0.0, "Modern.step", 0.0, "Modern.arrow", 2.0, "Modern.expression", 1.0,
                "Modern.unbraced", 3.0, "Modern.create", 1.0));
    }

    public void testModernNumControlStatements() {
        assertModern(calculate(MethodMetrics.NUM_CONTROL_STATEMENTS, modernFiles()), Map.of(
                "Modern.Point.sum", 0.0, "Modern.Op$1.apply", 0.0, "Modern.Op$2.apply", 1.0, "Modern$3.run", 2.0,
                "Modern.ready", 0.0, "Modern.step", 0.0, "Modern.arrow", 4.0, "Modern.expression", 5.0,
                "Modern.unbraced", 3.0, "Modern.create", 1.0));
    }

    public void testModernControlDensity() {
        // Hand values: 0/1 for methods without control statements, Op$2.apply 1/3, run 2/5 (if, for, init, i++, step),
        // arrow 4/7, unbraced 3/4, create 1/3.
        // expression: 5 control statements over 9 (8 statements plus the switch expression itself), because a switch
        // expression counts in the denominator as well as the numerator. The spec table said 5/8 before this ruling
        // (Control density <= 1 always), so the hand value is 5/9.
        assertModern(calculate(MethodMetrics.CONTROL_DENSITY, modernFiles()), Map.of(
                "Modern.Point.sum", 0.0, "Modern.Op$1.apply", 0.0, "Modern.Op$2.apply", 1.0 / 3, "Modern$3.run", 2.0 / 5,
                "Modern.ready", 0.0, "Modern.step", 0.0, "Modern.arrow", 4.0 / 7, "Modern.expression", 5.0 / 9,
                "Modern.unbraced", 3.0 / 4, "Modern.create", 1.0 / 3));
    }

    public void testModernDesignComplexity() {
        // create: the && and the if are decisions that contain the calls ready() and new StringBuilder()
        assertModern(calculate(MethodMetrics.DESIGN_COMPLEXITY, modernFiles()), Map.of(
                "Modern.Point.sum", 1.0, "Modern.Op$1.apply", 1.0, "Modern.Op$2.apply", 1.0, "Modern$3.run", 3.0,
                "Modern.ready", 1.0, "Modern.step", 1.0, "Modern.arrow", 3.0, "Modern.expression", 2.0,
                "Modern.unbraced", 4.0, "Modern.create", 3.0));
    }

    public void testModernCyclomaticComplexity() {
        assertModern(calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, modernFiles()), Map.of(
                "Modern.Point.sum", 1.0, "Modern.Op$1.apply", 1.0, "Modern.Op$2.apply", 2.0, "Modern$3.run", 3.0,
                "Modern.ready", 1.0, "Modern.step", 1.0, "Modern.arrow", 3.0, "Modern.expression", 3.0,
                "Modern.unbraced", 4.0, "Modern.create", 3.0));
    }

    // ---- Minimal value tests, computed by hand ----

    public void testConditionalNestingDepthIgnoresElseIfAndCountsNestedIfs() {
        final Map<String, Double> values = calculate(MethodMetrics.CONDITIONAL_NESTING_DEPTH,
                """
                class A {
                    void nested(boolean a, boolean b) {
                        if (a) {
                            if (b) {
                            } else if (a) {
                            }
                        }
                        if (b) {
                        }
                    }
                    void chain(boolean a) {
                        if (a) {
                        } else if (!a) {
                        } else {
                        }
                    }
                    void none() {}
                }
                """);
        // nested: outer if (1) > inner if (2); the else-if belongs to the inner chain; the second if is back at 1
        assertEquals(2.0, values.get("A.nested"));
        // chain: an else-if continues its chain and does not nest
        assertEquals(1.0, values.get("A.chain"));
        assertEquals(0.0, values.get("A.none"));
    }

    public void testLoopNestingDepthCountsEveryKindOfLoop() {
        final Map<String, Double> values = calculate(MethodMetrics.LOOP_NESTING_DEPTH,
                """
                class A {
                    void m(int[] xs) {
                        for (int x : xs) {
                            while (x > 0) {
                                do {
                                    x--;
                                } while (x > 5);
                            }
                        }
                        for (;;) {
                        }
                    }
                    void none() {}
                }
                """);
        // foreach (1) > while (2) > do (3); the last for sits at depth 1
        assertEquals(3.0, values.get("A.m"));
        assertEquals(0.0, values.get("A.none"));
    }

    public void testNumOverridesCountsEveryOverrideDownTheHierarchy() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_OVERRIDES,
                "class P { void m() {} void n() {} final void f() {} }",
                "class C1 extends P { void m() {} }",
                "class C2 extends C1 { void m() {} }");
        assertEquals(2.0, values.get("P.m"));   // C1.m and C2.m
        assertEquals(0.0, values.get("P.n"));
        assertFalse(values.containsKey("P.f")); // final: cannot be overridden, no row
        assertEquals(1.0, values.get("C1.m"));  // C2.m
        assertEquals(0.0, values.get("C2.m"));
    }

    public void testNumImplementationsCountsOnlyConcreteImplementations() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_IMPLEMENTATIONS,
                "interface I { void a(); void b(); }",
                "class X implements I { public void a() {} public void b() {} }",
                "abstract class Y implements I { public void a() {} }",
                "abstract class Z implements I { public abstract void a(); }");
        // I.a: X.a and Y.a are concrete, Z.a is abstract again. I.b: only X.b.
        assertEquals(2.0, values.get("I.a"));
        assertEquals(1.0, values.get("I.b"));
        // Z.a is itself abstract and has no concrete override
        assertEquals(0.0, values.get("Z.a"));
    }

    public void testADefaultMethodOfASubinterfaceIsAnImplementation() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_IMPLEMENTATIONS,
                "interface I { void a(); }",
                "interface J extends I { default void a() {} }");
        assertEquals(1.0, values.get("I.a"));
    }

    public void testOverridesAndImplementationsOnlyCountNamedClassesOfTheScope() {
        myFixture.addClass("class C2 extends P { void a() {} void m() {} }"); // outside the scope
        final List<PsiFile> files = addClasses(
                "abstract class P { abstract void a(); void m() {} }",
                "class C1 extends P { void a() {} void m() {} void g() { new P() { void a() {} void m() {} }; } }",
                "class C3 extends C2 { void a() {} void m() {} }",
                "enum E { X { void m() {} }; void m() {} }",
                "enum Op { PLUS { int apply() { return 1; } }; abstract int apply(); }");
        final AnalysisScope scope = scopeOf(files);
        final Map<String, Double> overrides = calculate(MethodMetrics.NUM_OVERRIDES, scope, files);
        final Map<String, Double> implementations = calculate(MethodMetrics.NUM_IMPLEMENTATIONS, scope, files);

        // C1 and C3 count; the anonymous class is left out and C2 is outside the scope
        assertEquals(2.0, overrides.get("P.m"));
        assertEquals(2.0, implementations.get("P.a"));
        assertEquals(0.0, overrides.get("C3.m"));
        // the body of an enum constant is an anonymous class
        assertEquals(0.0, overrides.get("E.m"));
        assertEquals(0.0, implementations.get("Op.apply"));
    }

    // Guard test: Base.s implements I.s for both Impl1 and Impl2, and counts once.
    public void testImplementationInheritedFromASuperclassCountsOnce() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_IMPLEMENTATIONS,
                "interface I { void s(); }",
                "class Base { public void s() {} }",
                "class Impl1 extends Base implements I {}",
                "class Impl2 extends Base implements I {}");
        assertEquals(1.0, values.get("I.s"));
    }

    public void testHalsteadEffortOfAMethod() {
        // operators: void, =, +, +  (N1 = 4, n1 = 3)   operands: f x 4 (N2 = 4, n2 = 1)
        // length 8, vocabulary 4, volume 8 * log2(4) = 16, difficulty 3/2 * 4/1 = 6, effort 96
        final Map<String, Double> values = calculate(MethodMetrics.HALSTEAD_EFFORT,
                """
                class A {
                    int f;
                    void m() { f = f + f + f; }
                }
                """);
        assertEquals(96.0, values.get("A.m"), EPS);
    }

    public void testComplexityMetricsHaveNoValueForAbstractMethodsButLinesDo() {
        final List<PsiFile> files = addClasses("abstract class A { abstract void a(); void b(boolean x) { if (x) {} } }");
        for (var metric : List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY, MethodMetrics.COGNITIVE_COMPLEXITY,
                MethodMetrics.HALSTEAD_VOLUME)) {
            final Map<String, Double> values = calculate(metric, files);
            assertFalse(metric.getId(), values.containsKey("A.a"));
            assertTrue(metric.getId(), values.containsKey("A.b"));
        }
        for (var metric : List.of(MethodMetrics.LINES_OF_CODE, MethodMetrics.NUM_PARAMETERS)) {
            final Map<String, Double> values = calculate(metric, files);
            assertTrue(metric.getId(), values.containsKey("A.a"));
            assertTrue(metric.getId(), values.containsKey("A.b"));
        }
    }

    public void testNumImplementationsHasAValueOnlyForAbstractMethods() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_IMPLEMENTATIONS,
                "interface I { void a(); default void d() {} }",
                "class X implements I { public void a() {} }",
                "class Y implements I { public void a() {} }");
        assertEquals(2.0, values.get("I.a"));
        assertFalse(values.containsKey("I.d"));
        assertFalse(values.containsKey("X.a"));
    }

    public void testCodeOfAnAnonymousClassInsideAMethodCountsForTheMethod() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_LOOPS,
                "class A { void m() { new Runnable() { public void run() { for (;;) {} } }; } }");
        assertEquals(1.0, values.get("A.m"));
        assertEquals(values.toString(), 1, values.size());
    }

    public void testNumReturnPointsMeasuresAMethodInsideALambdaOfAFieldInitializer() {
        final String source = """
                import java.util.function.Supplier;
                class A { Supplier<Object> s = () -> new Object() { public String toString() { return ""; } }; }
                """;
        final List<PsiFile> files = addClasses(source);
        final Map<String, Double> returnPoints = calculate(MethodMetrics.NUM_RETURN_POINTS, files);
        assertEquals(returnPoints.toString(), 1.0,
                returnPoints.entrySet().stream().filter(e -> e.getKey().endsWith(".toString"))
                        .findFirst().orElseThrow().getValue());
        final Map<String, Double> statements = calculate(MethodMetrics.NUM_STATEMENTS, files);
        assertEquals(statements.toString(), 1.0,
                statements.entrySet().stream().filter(e -> e.getKey().endsWith(".toString"))
                        .findFirst().orElseThrow().getValue());
    }

    public void testNumReturnPointsIgnoresReturnsOfNestedMethodsAndLambdas() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS,
                """
                import java.util.function.Supplier;
                class A {
                    int m(boolean b) {
                        Runnable r = new Runnable() { public void run() { return; } };
                        Supplier<Integer> s = () -> { return 1; };
                        if (b) return 1;
                        return 2;
                    }
                }
                """);
        assertEquals(2.0, values.get("A.m"));
    }

    // ---- Characterization of the control statement metrics: the golden fixtures have no switch, yield,
    // synchronized or labelled statements. The values are pinned exactly (they are today's, not hand values). ----

    private static final String CONTROL_SOURCE = """
            class Q {
                int f;
                int all(int k, int[] xs, Object o, boolean a, boolean b) {
                    int n = 0;
                    n++;
                    for (int i = 0, j = 0; i < k; i++, j++) {
                        if (i == 2) continue;
                        if (i == 5) break;
                    }
                    for (int x : xs) { n += x; }
                    outer:
                    while (a) {
                        do {
                            if (b) break outer;
                        } while (b);
                    }
                    switch (k) {
                        case 1:
                        case 2: { n++; break; }
                        case 3: n--; break;
                        default: n = 0;
                    }
                    switch (o) {
                        case Integer i when i > 0 -> { n++; }
                        case String s -> n--;
                        default -> { }
                    }
                    n += switch (k) {
                        case 6 -> 1;
                        default -> { yield a && b ? 2 : 3; }
                    };
                    synchronized (this) { n++; }
                    try { n = n / k; } catch (ArithmeticException e) { throw new IllegalStateException(e); }
                        finally { f = n; }
                    if (a) { n = 1; } else if (b) { n = 2; } else { n = 3; }
                    { n++; }
                    assert n > 0;
                    return n;
                }
                void nested(boolean a, int k) {
                    while (a) {
                        if (k > 0) {
                            synchronized (this) {
                                try {
                                    switch (k) { case 1: { if (a) { k--; } } default: k++; }
                                } finally { k = 0; }
                            }
                        }
                    }
                }
            }
            """;

    public void testControlStatementMetricsCharacterization() {
        final List<PsiFile> files = addClasses(CONTROL_SOURCE);
        assertCharacterized(files, MethodMetrics.QCP_CORRECTNESS, 144.2058823529412, 41.0);
        assertCharacterized(files, MethodMetrics.QCP_MAINTAINABILITY, 502.0, 108.0);
        assertCharacterized(files, MethodMetrics.QCP_RELIABILITY, 248.0, 65.0);
        assertCharacterized(files, MethodMetrics.NUM_CONTROL_STATEMENTS, 29.0, 8.0);
        assertCharacterized(files, MethodMetrics.CONTROL_DENSITY, 0.5576923076923077, 0.7272727272727273);
        assertCharacterized(files, MethodMetrics.NUM_BRANCH_STATEMENTS, 3.0, 0.0);
        assertCharacterized(files, MethodMetrics.CONDITIONAL_NESTING_DEPTH, 1.0, 2.0);
        assertCharacterized(files, MethodMetrics.COGNITIVE_COMPLEXITY, 23.0, 10.0);
        assertCharacterized(files, MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, 8.0, 1.0);
        assertCharacterized(files, MethodMetrics.DESIGN_COMPLEXITY, 2.0, 1.0);
        assertCharacterized(files, MethodMetrics.CYCLOMATIC_COMPLEXITY, 19.0, 5.0);
        assertCharacterized(files, MethodMetrics.NUM_EXECUTABLE_STATEMENTS, 22.0, 3.0);
        assertCharacterized(files, MethodMetrics.HALSTEAD_LENGTH, 137.0, 27.0);
        assertCharacterized(files, MethodMetrics.HALSTEAD_DIFFICULTY, 59.20588235294118, 20.0);
        assertCharacterized(files, MethodMetrics.NUM_METHOD_CALLS, 1.0, 0.0);
        assertCharacterized(files, MethodMetrics.NUM_RETURN_POINTS, 1.0, 1.0);
    }

    private void assertCharacterized(List<PsiFile> files, MetricDefinition metric, double all, double nested) {
        final Map<String, Double> values = calculate(metric, files);
        assertEquals(metric.getId(), all, values.get("Q.all"), 0.0);
        assertEquals(metric.getId(), nested, values.get("Q.nested"), 0.0);
    }

    public void testDesignComplexityCountsCallsInTheConditionsOfDecisionsInsideACaseAsInsideAnIf() {
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, List.of(myFixture.addClass("""
                class A {
                    boolean p(int x) { return true; }
                    void inIf(int k) { if (k == 1) { if (p(k)) k++; } }
                    void inRule(int k) { switch (k) { case 1 -> { if (p(k)) k++; } default -> { } } }
                    void inGroup(int k) { switch (k) { case 1: if (p(k)) { k++; } case 2: foo(); } }
                    void inLoopOfRule(int k) { switch (k) { case 1 -> { while (p(k)) k--; } default -> { } } }
                    void foo() {}
                }
                """).getContainingFile()));
        // the condition of the inner if or loop is part of the body of the branch that holds it, in a switch as in an
        // if: the outer branch counts, the inner decision does not, since its own branch calls nothing
        assertEquals(2.0, design.get("A.inIf"));
        assertEquals(2.0, design.get("A.inRule"));
        assertEquals(3.0, design.get("A.inGroup"));
        assertEquals(2.0, design.get("A.inLoopOfRule"));
    }

    public void testDesignComplexityOfElseIfChainsAndOfLoopsWithACallInTheConditionOfAnInnerIf() {
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, List.of(myFixture.addClass("""
                class A {
                    int x;
                    boolean p(int k) { return true; }
                    void foo() {}
                    void callInElseIfCondition(int k) { if (k == 1) { x = 1; } else if (p(k)) { x = 2; } }
                    void callInLastElse(int k) { if (k == 1) { x = 1; } else if (k == 2) { x = 2; } else { foo(); } }
                    void noCall(int k) { if (k == 1) { x = 1; } else if (k == 2) { x = 2; } else { x = 3; } }
                    void forEachWithInnerIf(int[] a) { for (int i : a) { if (p(i)) { x++; } } }
                    void whileWithInnerIf(int k) { while (k > 0) { if (p(k)) { x++; } k--; } }
                    void callInLoopCondition(int k) { while (p(k)) { k--; } }
                }
                """).getContainingFile()));
        // an else if is the else branch of the if before it: the call in the condition of the else if is in that
        // branch, so the first if counts, and the else if, whose own branch calls nothing, does not: 1 + 1
        assertEquals(2.0, design.get("A.callInElseIfCondition"));
        // the last else is in the branch of both ifs of the chain: 1 + 2
        assertEquals(3.0, design.get("A.callInLastElse"));
        assertEquals(1.0, design.get("A.noCall"));
        // the condition of the inner if is part of the body of the loop: the loop counts, the if does not: 1 + 1
        assertEquals(2.0, design.get("A.forEachWithInnerIf"));
        assertEquals(2.0, design.get("A.whileWithInnerIf"));
        // the condition of the loop is not its body
        assertEquals(1.0, design.get("A.callInLoopCondition"));
    }

    public void testNestingDepthCountsTheInitializerBlockOfAnAnonymousClass() {
        final List<PsiFile> files = addClasses(
                "class A { Object m() { return new Object() { int f; { f = 1; } }; } }");
        assertEquals(2.0, calculate(MethodMetrics.NESTING_DEPTH, files).get("A.m"));
    }

    public void testALabelledBreakOutOfASwitchIsABranchStatement() {
        final List<PsiFile> files = addClasses(
                """
                class A {
                    void labelled(int k, boolean a) { sw: switch (k) { case 1: while (a) { break sw; } } }
                    void unlabelled(int k) { switch (k) { case 1: break; default: break; } }
                    void outOfTheLoop(int k, boolean a) { out: while (a) { switch (k) { case 1: break out; } } }
                }
                """);
        assertEquals(Map.of("A.labelled", 1.0, "A.unlabelled", 0.0, "A.outOfTheLoop", 1.0),
                calculate(MethodMetrics.NUM_BRANCH_STATEMENTS, files));
        // the quality criteria profiles add up the same count
        final Map<String, Double> withLabel = calculate(MethodMetrics.QCP_RELIABILITY, addClasses(
                "class B { void m(int k, boolean a) { sw: switch (k) { case 1: while (a) { break sw; } } } }"));
        final Map<String, Double> withContinue = calculate(MethodMetrics.QCP_RELIABILITY, addClasses(
                "class C { void m(int k, boolean a) { sw: switch (k) { case 1: while (a) { continue; } } } }"));
        assertEquals(withContinue.get("C.m"), withLabel.get("B.m"));
        // the one that also leaves a loop of the switch is a jump, of the case and of the loop; one that only leaves
        // the switch, with a label or without, keeps the control flow structured
        assertEquals(3.0, calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, files).get("A.labelled"));
        assertEquals(Map.of("D.m", 1.0), calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, addClasses(
                "class D { void m(int k, boolean a) { sw: switch (k) { case 1: if (a) { break sw; } } } }")));
    }

    public void testANullInTheMiddleOfAChainOfComparisonsIsOneNullCheck() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_NULL_CHECKS,
                """
                class A {
                    boolean middle(Object a, boolean b) { return a == null == b; }
                    boolean first(Object a, boolean b) { return null != a == b; }
                    boolean both(Object a, Object b) { return a == null == (b == null); }
                    boolean last(Object a, Object b) { return a == b == null; }
                }
                """);
        assertEquals(Map.of("A.middle", 1.0, "A.first", 1.0, "A.both", 2.0, "A.last", 1.0), values);
    }

    public void testAConstantCastIsOneOperandAndOneExpression() {
        final List<PsiFile> files = addClasses(
                """
                class A {
                    byte constant() { return (byte) 1; }
                    byte variable(int i) { return (byte) i; }
                    Object notConstant() { return (Object) "a"; }
                }
                """);
        final Map<String, Double> length = calculate(MethodMetrics.HALSTEAD_LENGTH, files);
        // operators: byte, return   operand: (byte) 1
        assertEquals(3.0, length.get("A.constant"));
        // operators: byte, int, return, byte   operand: i
        assertEquals(5.0, length.get("A.variable"));
        // operator: return   operand: "a"
        assertEquals(2.0, length.get("A.notConstant"));
        // JLS 15.29: a cast to a type other than a primitive one or String is no constant, so its operand counts too
        assertEquals(Map.of("A.constant", 1.0, "A.variable", 2.0, "A.notConstant", 2.0),
                calculate(MethodMetrics.NUM_EXPRESSIONS, files));
    }

    // One call or jump at the end of a long chain is in the branch of every if of the chain, and none is without it
    public void testEssentialAndDesignComplexityOfALongElseIfChain() {
        final int branches = 200;
        final StringBuilder chain = new StringBuilder("if (k == 0) { x = 0; }");
        for (int i = 1; i < branches; i++) {
            chain.append(" else if (k == ").append(i).append(") { x = ").append(i).append("; }");
        }
        final List<PsiFile> files = addClasses("class A { int x; void f() {} void plain(int k) { " + chain
                + " } void calls(int k) { " + chain + " else { f(); } } void jumps(int k) { " + chain
                + " else { return; } } }");
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, files);
        assertEquals(1.0, design.get("A.plain"));
        assertEquals(1.0 + branches, design.get("A.calls"));
        assertEquals(1.0, design.get("A.jumps"));
        final Map<String, Double> essential = calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, files);
        assertEquals(1.0, essential.get("A.plain"));
        assertEquals(1.0, essential.get("A.calls"));
        assertEquals(1.0 + branches, essential.get("A.jumps"));
    }

    public void testTheJumpsOfLambdasAndClassesDoNotKeepTheDecisionsAroundThem() {
        final Map<String, Double> essential = calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY,
                """
                class A {
                    void lambda(boolean a) { if (a) { Runnable r = () -> { return; }; } }
                    void anonymous(boolean a) { if (a) { new Object() { void f() { return; } }; } }
                    void insideTheLambda(boolean a) { if (a) { Runnable r = () -> { if (a) { return; } }; } }
                    void both(boolean a) { if (a) { Runnable r = () -> { return; }; return; } }
                }
                """);
        assertEquals(Map.of("A.lambda", 1.0, "A.anonymous", 1.0, "A.insideTheLambda", 2.0, "A.both", 2.0), essential);
    }
}
