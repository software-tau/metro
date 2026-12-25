package stau.metro.metrics.psi;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// `method.type-dispatch`, `method.empty-catches`, `method.log-only-catches`, `method.rethrows-without-cause` and
/// their class twins for Java, with values computed by hand.
public class CodeSmellsTest extends MetricTestCase {

    private static final String SHAPES = "class Shape { }";
    private static final String CIRCLE = "class Circle extends Shape { }";
    private static final String SQUARE = "class Square extends Shape { }";

    private static final String LOGGER = """
            class Logger {
                void warn(String message, Throwable t) { }
                void error(String message) { }
                boolean isDebugEnabled() { return false; }
            }
            """;

    private void assertValue(double expected, Metric metric, String key, List<PsiFile> files) {
        final Map<String, Double> values = calculate(metric, files);
        assertNotNull(metric.getId() + ": " + key + " has no value in " + values, values.get(key));
        assertEquals(metric.getId() + ": " + values, expected, values.get(key), 1e-9);
    }

    // ---------------------------------------------------------------- type dispatch

    public void testEachInstanceofCountsWithOrWithoutAPattern() {
        final List<PsiFile> files = addClasses(SHAPES, CIRCLE, SQUARE, """
                class Painter {
                    String name(Object s) {
                        if (s instanceof Circle) return "c";
                        if (s instanceof Square sq) return "s";
                        if (!(s instanceof String)) return "?";
                        if (s instanceof Missing) return "m";
                        return "x";
                    }
                    Object cast(Object s) { return (Circle) s; }
                }
                """);
        // Circle, Square, String (of a library) and Missing (that does not resolve); a cast is no type test
        assertValue(4, MethodMetrics.TYPE_DISPATCH, "Painter.name", files);
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "Painter.cast", files);
        assertValue(4, ClassMetrics.TYPE_DISPATCH, "Painter", files);
    }

    public void testEachTypePatternOfACaseLabelCountsOnce() {
        final List<PsiFile> files = addClasses("record Point(int x, int y) { }", """
                class Switcher {
                    String m(Object o) {
                        return switch (o) {
                            case Integer i when i > 0 -> "positive";
                            case Integer i -> "int";
                            case Point(int x, Integer y) -> "point";
                            case String s -> "s";
                            default -> "o";
                        };
                    }
                    boolean n(Object o) { return o instanceof Point(var x, Integer y); }
                    int constants(int k) { return switch (k) { case 1 -> 10; default -> 0; }; }
                }
                """);
        // Integer (guarded), Integer, Point (its nested patterns are not tests of their own) and String
        assertValue(4, MethodMetrics.TYPE_DISPATCH, "Switcher.m", files);
        // a record pattern in an instanceof is one test
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "Switcher.n", files);
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "Switcher.constants", files);
    }

    public void testATypeOfASealedHierarchyOfTheProjectDoesNotCount() {
        final List<PsiFile> files = addClasses(
                "sealed interface Expr permits Num, Add { }",
                "record Num(int v) implements Expr { }",
                "final class Add implements Expr { Expr l; Expr r; }",
                "sealed abstract class Vehicle permits Car { }",
                "non-sealed class Car extends Vehicle { }",
                "class SportsCar extends Car { }",
                """
                class Eval {
                    int eval(Expr e) {
                        if (e instanceof Num n) return n.v();
                        return switch (e) {
                            case Num(int v) -> v;
                            case Add a -> eval(a.l) + eval(a.r);
                        };
                    }
                    boolean fast(Object o) {
                        return o instanceof SportsCar || o instanceof Expr || o instanceof Runnable;
                    }
                }
                """);
        // the permitted subclasses are in other files; SportsCar is a subtype of a sealed class at depth 2, below a
        // non-sealed one; Runnable is no sealed type
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "Eval.eval", files);
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "Eval.fast", files);
    }

    public void testATypeParameterCountsWhateverItsBound() {
        final List<PsiFile> files = addClasses("sealed interface Expr permits Num { }",
                "record Num(int v) implements Expr { }", """
                class Generic<T extends Expr> {
                    boolean m(Expr e) { return e instanceof T; }
                    boolean n(Expr e) { return e instanceof Num; }
                }
                """);
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "Generic.m", files);
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "Generic.n", files);
    }

    public void testASealedKotlinClassIsASealedHierarchyForJava() {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("p/Result.kt", """
                package p
                sealed class Result {
                    class Ok : Result()
                    class Err : Result()
                }
                open class Plain
                """));
        files.add(myFixture.addFileToProject("p/Handler.java", """
                package p;
                class Handler {
                    String m(Object o) {
                        if (o instanceof Result.Ok) return "ok";
                        if (o instanceof Result) return "result";
                        return o instanceof Plain ? "plain" : "other";
                    }
                }
                """));
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "p.Handler.m", files);
    }

    public void testInstanceofInEqualsDoesNotCount() {
        final List<PsiFile> files = addClasses("""
                class Money {
                    int cents;
                    @Override public boolean equals(Object o) {
                        java.util.function.Predicate<Object> same = x -> x instanceof Money;
                        return o instanceof Money m && m.cents == cents && same.test(o);
                    }
                    boolean same(Object o) { return o instanceof Money; }
                    Object comparator() {
                        return new Object() {
                            boolean match(Object o) { return o instanceof Money; }
                            @Override public boolean equals(Object o) { return o instanceof Money; }
                        };
                    }
                    @Override public int hashCode() { return cents; }
                }
                """,
                "class TwoParameters { boolean equals(Object o, Object p) { return o instanceof Money; } }",
                "class Static { static boolean equals(Object o) { return o instanceof Money; } }",
                "class Typed { boolean equals(Money m) { return ((Object) m) instanceof Money; } }", """
                record Pair(int a, int b) {
                    @Override public boolean equals(Object o) { return o instanceof Pair p && p.a == a && p.b == b; }
                }
                """, "record Plain(int a) { }");
        // in equals(Object), its lambda included
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "Money.equals", files);
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "Money.same", files);
        // the equals of the anonymous class does not count, its other method does
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "Money.comparator", files);
        assertValue(2, ClassMetrics.TYPE_DISPATCH, "Money", files);
        // an equals with two parameters, a static one or one of another parameter type is not equals(Object)
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "TwoParameters.equals", files);
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "Static.equals", files);
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "Typed.equals", files);
        // a record: its explicit equals, and the generated one, which is no code
        assertValue(0, ClassMetrics.TYPE_DISPATCH, "Pair", files);
        assertValue(0, ClassMetrics.TYPE_DISPATCH, "Plain", files);
    }

    // ---------------------------------------------------------------- empty and log-only catch blocks

    public void testEmptyAndLogOnlyCatchBlocks() {
        final List<PsiFile> files = addClasses(LOGGER, """
                class Catches {
                    static final Logger LOG = new Logger();
                    final Logger logger = new Logger();
                    final Logger audit = new Logger();
                    final RuntimeException other = new RuntimeException();
                    void run() { }
                    void m() {
                        try { run(); } catch (RuntimeException e) { }
                        try { run(); } catch (RuntimeException ignored) { /* nothing to do */ }
                        try { run(); } catch (RuntimeException e) { ; }
                        try { run(); } catch (RuntimeException e) { LOG.warn("failed", e); }
                        try { run(); } catch (RuntimeException e) { e.printStackTrace(); }
                        try { run(); } catch (RuntimeException e) {
                            // the error is reported
                            this.logger.error("failed");
                        }
                        try { run(); } catch (RuntimeException e) { LOG.warn("failed", e); return; }
                        try { run(); } catch (RuntimeException e) { audit.warn("failed", e); }
                        try { run(); } catch (RuntimeException e) { LOG.isDebugEnabled(); }
                        try { run(); } catch (RuntimeException e) { other.printStackTrace(); }
                        try { run(); } catch (IllegalStateException | IllegalArgumentException e) { } finally { run(); }
                        try { run(); } finally { }
                    }
                }
                """);
        // comments only, an empty statement only, and a multi-catch; a finally block is not a catch block
        assertValue(4, MethodMetrics.EMPTY_CATCHES, "Catches.m", files);
        // LOG.warn, e.printStackTrace() and this.logger.error with a comment; not one that also returns, nor a call on
        // a field named otherwise, nor a method that does not log, nor printStackTrace of another exception
        assertValue(3, MethodMetrics.LOG_ONLY_CATCHES, "Catches.m", files);
        assertValue(0, MethodMetrics.EMPTY_CATCHES, "Catches.run", files);
    }

    // ---------------------------------------------------------------- rethrows without cause

    public void testARethrowThatKeepsOrLosesTheCause() {
        final List<PsiFile> files = addClasses("""
                class Rethrows {
                    void run() { }
                    static IllegalStateException wrap(Throwable t) { return new IllegalStateException(t); }
                    void m() {
                        try { run(); } catch (RuntimeException e) { throw new IllegalStateException("failed", e); }
                        try { run(); } catch (RuntimeException e) { throw new IllegalStateException(e.getMessage()); }
                        try { run(); } catch (RuntimeException e) { throw new IllegalStateException("failed"); }
                        try { run(); } catch (RuntimeException e) { throw wrap(e); }
                        try { run(); } catch (RuntimeException e) {
                            throw (IllegalStateException) new IllegalStateException("failed").initCause(e);
                        }
                        try { run(); } catch (RuntimeException e) { throw new IllegalStateException(e.getCause()); }
                        try { run(); } catch (RuntimeException e) { throw (e); }
                        try { run(); } catch (RuntimeException e) {
                            try { run(); } catch (Error inner) { throw new IllegalStateException(e); }
                        }
                        try { run(); } catch (RuntimeException e) {
                            Runnable r = () -> { throw new IllegalStateException("in a lambda"); };
                        }
                        try { run(); } catch (RuntimeException e) {
                            new Object() { void f() { throw new IllegalStateException("in a class"); } };
                        }
                        throw new IllegalStateException("outside a catch");
                    }
                }
                """);
        // e.getMessage(), "failed" and the lambda; the cause is kept as an argument, through a factory, by initCause,
        // as getCause() and from an outer catch; a variable is not judged, nor a throw in an anonymous class or
        // outside a catch
        assertValue(3, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Rethrows.m", files);
        assertValue(3, ClassMetrics.RETHROWS_WITHOUT_CAUSE, "Rethrows", files);
    }

    public void testACauseIsPassedByAnyReferenceThatIsNotOnlyItsMessage() {
        final List<PsiFile> files = addClasses("""
                class Errors { static RuntimeException format(Throwable t) { return new RuntimeException(t); } }
                """, """
                class Causes {
                    void run() throws Exception { }
                    void m() {
                        try { run(); } catch (java.lang.reflect.InvocationTargetException e) {
                            throw new IllegalStateException(e.getTargetException());
                        }
                        try { run(); } catch (Exception e) {
                            throw new IllegalStateException("failed", e.getCause() != null ? e.getCause() : e);
                        }
                        try { run(); } catch (Exception e) {
                            Throwable cause = e.getCause();
                            throw new IllegalStateException(cause);
                        }
                        try { run(); } catch (Exception e) { throw new IllegalStateException(e.toString(), e); }
                        try { run(); } catch (java.util.concurrent.ExecutionException e) {
                            if (e.getCause() instanceof java.io.IOException io) {
                                throw new java.io.UncheckedIOException(io);
                            }
                        }
                        try { run(); } catch (java.util.concurrent.ExecutionException e) {
                            switch (e.getCause()) {
                                case java.io.IOException io -> throw new java.io.UncheckedIOException(io);
                                default -> throw new IllegalStateException(e);
                            }
                        }
                        try { run(); } catch (Exception e) { throw Errors.format(e); }
                        try { run(); } catch (Exception e) {
                            Object other = new Object();
                            if (other instanceof String text) throw new IllegalStateException(text);
                        }
                        try { run(); } catch (Exception e) {
                            String text = e.getMessage();
                            throw new IllegalStateException(text);
                        }
                        try { run(); } catch (Exception e) { throw new IllegalStateException(e.getMessage()); }
                        try { run(); } catch (Exception e) { throw new IllegalStateException("failed: " + e); }
                        try { run(); } catch (Exception e) { throw new IllegalStateException(String.valueOf(e)); }
                        try { run(); } catch (Exception e) {
                            throw new IllegalStateException(String.format("%s", e.getLocalizedMessage()));
                        }
                    }
                }
                """);
        // kept: getTargetException(), a conditional of getCause() and e, a local initialized with getCause(), e as the
        // second argument, the variable of a pattern of instanceof and of a case label on getCause(), and a thrown call
        // named format; lost: a pattern variable of something else, a local with the message, getMessage(), a
        // concatenation, String.valueOf and String.format, which keep only the text
        assertValue(6, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Causes.m", files);
    }

    public void testALocalThatHoldsOnlyTheTextOfTheExceptionLosesTheCause() {
        final List<PsiFile> files = addClasses("""
                class Errors { static RuntimeException format(Throwable t) { return new RuntimeException(t); } }
                """, """
                class Texts {
                    void run() throws Exception { }
                    void m() {
                        try { run(); } catch (Exception e) {
                            String text = String.format("failed: %s", e);
                            throw new IllegalStateException(text);
                        }
                        try { run(); } catch (Exception e) {
                            String text = String.valueOf(e);
                            throw new IllegalStateException(text);
                        }
                        try { run(); } catch (Exception e) {
                            String text = "%s".formatted(e);
                            throw new IllegalStateException(text, e);
                        }
                        try { run(); } catch (Exception e) {
                            Throwable cause = (Throwable) e;
                            throw new IllegalStateException(cause);
                        }
                        try { run(); } catch (Exception e) { throw Errors.format(e); }
                    }
                }
                """);
        // the text of String.format and of String.valueOf; kept: e as the second argument, a local with e itself and
        // the thrown call named format
        assertValue(2, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Texts.m", files);
    }

    // The message is of the exception that the call, the cast or the cause gives, which is lost with it
    public void testTheMessageOfWhatIsMadeOfTheExceptionLosesTheCause() {
        final List<PsiFile> files = addClasses("""
                class Errors { static RuntimeException format(Throwable t) { return new RuntimeException(t); } }
                """, """
                class Messages {
                    void run() throws Exception { }
                    void ofACall() {
                        try { run(); } catch (Exception e) { throw new RuntimeException(Errors.format(e).getMessage()); }
                    }
                    void ofTheCause() {
                        try { run(); } catch (Exception e) { throw new RuntimeException(e.getCause().getMessage()); }
                    }
                    void cast() {
                        try { run(); } catch (Exception e) { throw new RuntimeException(((Throwable) e).toString()); }
                    }
                    void joined() {
                        try { run(); } catch (Exception e) { throw new RuntimeException("failed: " + e.getCause()); }
                    }
                    void local() {
                        try { run(); } catch (Exception e) {
                            String text = Errors.format(e).getMessage();
                            throw new RuntimeException(text);
                        }
                    }
                    void kept() {
                        try { run(); } catch (Exception e) { throw new RuntimeException(e.getMessage(), Errors.format(e)); }
                    }
                }
                """);
        for (final String lost : List.of("ofACall", "ofTheCause", "cast", "joined", "local")) {
            assertValue(1, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Messages." + lost, files);
        }
        assertValue(0, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Messages.kept", files);
    }

    // What a method of those names gives is a text unless its type is that of an exception, which has the cause
    public void testACallNamedAsAFormatterThatGivesAnExceptionKeepsTheCause() {
        final List<PsiFile> files = addClasses("""
                class Errors {
                    static RuntimeException format(Throwable t) { return new RuntimeException(t); }
                    static <T extends Throwable> T valueOf(T t) { return t; }
                    static Object formatted(Throwable t) { return t.getMessage(); }
                }
                """, """
                class Factories {
                    void run() throws Exception { }
                    void local() {
                        try { run(); } catch (Exception e) {
                            RuntimeException wrapped = Errors.format(e);
                            throw new RuntimeException(wrapped);
                        }
                    }
                    void cast() {
                        try { run(); } catch (Exception e) {
                            var wrapped = Errors.valueOf(e);
                            throw (RuntimeException) wrapped.fillInStackTrace();
                        }
                    }
                    void argument() { try { run(); } catch (Exception e) { throw new RuntimeException(Errors.format(e)); } }
                    void object() {
                        try { run(); } catch (Exception e) {
                            Object text = Errors.formatted(e);
                            throw new RuntimeException((String) text);
                        }
                    }
                    void missing() {
                        try { run(); } catch (Exception e) { throw new RuntimeException(Missing.format(e)); }
                    }
                }
                """);
        assertValue(0, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Factories.local", files);
        assertValue(0, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Factories.cast", files);
        assertValue(0, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Factories.argument", files);
        assertValue(1, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Factories.object", files);
        // one that does not resolve is known by its name only
        assertValue(1, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "Factories.missing", files);
    }

    // ---------------------------------------------------------------- the code of a class and of a method

    public void testTheCodeOfAClassLeavesOutItsNestedClasses() {
        final List<PsiFile> files = addClasses("""
                class Outer {
                    Runnable r = () -> { try { run(); } catch (RuntimeException e) { } };
                    static void run() { }
                    void a() { try { run(); } catch (RuntimeException e) { } }
                    static class Nested {
                        void b() { try { run(); } catch (RuntimeException e) { } }
                    }
                }
                """);
        // the field initializer and a; the nested class has its own row
        assertValue(2, ClassMetrics.EMPTY_CATCHES, "Outer", files);
        assertValue(1, ClassMetrics.EMPTY_CATCHES, "Outer.Nested", files);
        assertValue(0, ClassMetrics.LOG_ONLY_CATCHES, "Outer", files);
    }

    public void testAnAbstractMethodAndAnInterfaceHaveNoValue() {
        final List<PsiFile> files = addClasses("abstract class A { abstract void m(); }",
                "interface I { default void d() { try { } catch (RuntimeException e) { } } }");
        for (final Metric metric : List.of(MethodMetrics.TYPE_DISPATCH, MethodMetrics.EMPTY_CATCHES,
                MethodMetrics.LOG_ONLY_CATCHES, MethodMetrics.RETHROWS_WITHOUT_CAUSE)) {
            assertFalse(metric.getId(), calculate(metric, files).containsKey("A.m"));
        }
        // the default method of an interface is a method with a body
        assertValue(1, MethodMetrics.EMPTY_CATCHES, "I.d", files);
        assertFalse(calculate(ClassMetrics.EMPTY_CATCHES, files).containsKey("I"));
    }

    public void testTheCountsOfAMethodAreWorkedOutOncePerRun() {
        final PsiFile file = addClasses("class A { void m(Object o) { if (o instanceof String) { } } }").get(0);
        final PsiMethod method = ((PsiJavaFile) file).getClasses()[0].findMethodsByName("m", false)[0];
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final CodeSmells smells = CodeSmells.ofMethod(method, context);
        assertSame(smells, CodeSmells.ofMethod(method, context));
        assertEquals(new CodeSmells(1, 0, 0, 0), smells);
    }
}
