package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.LoggedErrors;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs every registered metric over sources that stress the PSI: the newest Java the harness admits, and code that does
 * not compile (the normal state of a project being edited). No metric may fail: no error or warning in the log and no
 * partial metric in the run.
 */
public class MetricsRunnerSmokeTest extends LightJavaCodeInsightFixtureTestCase {

    private static final LightProjectDescriptor JAVA_25 = new ProjectDescriptor(LanguageLevel.JDK_25);

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_25;
    }

    public void testEveryMetricOverModernJava() {
        myFixture.addFileToProject("modern/Shapes.java", """
                package modern;
                public sealed interface Shapes permits Shapes.Circle, Shapes.Square, Shapes.Pair {
                    record Circle(double r) implements Shapes { }
                    record Square(double side) implements Shapes {
                        public Square {
                            if (side < 0) throw new IllegalArgumentException("negative");
                        }
                    }
                    record Pair(Shapes first, Shapes second) implements Shapes { }
                    default String describe() { return helper() + name(); }
                    private String helper() { return "shape "; }
                    static String name() { return "n"; }
                }
                """);
        myFixture.addFileToProject("modern/Modern.java", """
                package modern;
                import java.util.function.Function;
                import java.util.List;
                public class Modern {
                    static final List<String> NAMES;
                    static {
                        NAMES = List.of("a", "b");
                    }
                    enum Op {
                        PLUS { int apply(int a, int b) { return a + b; } },
                        TIMES { int apply(int a, int b) { return a * b; } };
                        abstract int apply(int a, int b);
                    }
                    static double area(Shapes s) {
                        return switch (s) {
                            case Shapes.Circle(double r) when r > 10 -> -1;
                            case Shapes.Circle(double r) -> Math.PI * r * r;
                            case Shapes.Square(double side) -> side * side;
                            case Shapes.Pair(Shapes.Circle(double a), Shapes.Square(double b)) -> a + b;
                            case Shapes.Pair(Shapes a, Shapes b) -> area(a) + area(b);
                        };
                    }
                    static boolean twoCircles(Object o) {
                        if (o instanceof Shapes.Pair(Shapes.Circle(var a), Shapes.Circle _)) {
                            return a > 0;
                        }
                        return false;
                    }
                    static int unnamed(List<String> items) {
                        int n = 0;
                        for (String _ : items) { n++; }
                        try {
                            Integer.parseInt("1");
                        } catch (NumberFormatException _) {
                            n--;
                        }
                        return n;
                    }
                    static final Function<Integer, Integer> FACT = new Function<>() {
                        public Integer apply(Integer n) { return n <= 1 ? 1 : n * this.apply(n - 1); }
                    };
                    Function<Integer, Integer> fib;
                    void init() {
                        fib = n -> n < 2 ? n : fib.apply(n - 1) + fib.apply(n - 2);
                        class Local { int twice(int x) { return x * 2; } }
                        System.out.println(new Local().twice(Op.PLUS.apply(1, 2)));
                    }
                }
                """);
        assertNoMetricFails();
    }

    public void testEveryMetricOverCodeThatDoesNotCompile() {
        // a syntax error in the middle of a method
        myFixture.addFileToProject("broken/Syntax.java", """
                package broken;
                public class Syntax {
                    int first(int a) {
                        int b = a +;
                        if (b > ) { return 1
                        for (int i = 0; i < ; i++) { b++; }
                        return b;
                    }
                    int second() { return 2; }
                }
                """);
        // unresolved type, method and field
        myFixture.addFileToProject("broken/Unresolved.java", """
                package broken;
                public class Unresolved extends Missing implements AlsoMissing {
                    Nowhere field;
                    int use(Ghost g) {
                        missingMethod(g.nothing());
                        this.noField = Other.CONSTANT + undefined;
                        return new Phantom().count();
                    }
                }
                """);
        // cyclic inheritance, a class that extends itself, constants that refer to each other
        myFixture.addFileToProject("broken/Cycles.java", """
                package broken;
                class A extends B { }
                class B extends A { }
                class Self extends Self { }
                interface I extends J { }
                interface J extends I { }
                class Constants {
                    static final int X = Y + 1;
                    static final int Y = X + 1;
                }
                """);
        // a method that is never closed
        myFixture.addFileToProject("broken/Unclosed.java", """
                package broken;
                public class Unclosed {
                    void open() {
                        if (true) {
                            System.out.println("x");
                """);
        assertNoMetricFails();
    }

    private void assertNoMetricFails() {
        final MetricsProfile profile = BackgroundRun.enabledProfile("smoke", CatalogTestSupport.builtInMetrics());
        final MetricsRun run = new MetricsRun();
        final LoggedErrors.Logged logged = LoggedErrors.capture(() -> PlatformTestUtil.waitForFuture(
                BackgroundRun.start(getProject(), new AnalysisScope(getProject()), profile, run, indicator -> { }),
                120_000));
        final List<String> problems = new ArrayList<>();
        for (int i = 0; i < logged.errors().size(); i++) {
            final Throwable t = logged.errorCauses().get(i);
            problems.add("ERROR " + logged.errors().get(i) + (t == null ? "" : " :: " + t));
        }
        for (int i = 0; i < logged.warnings().size(); i++) {
            final Throwable t = logged.warningCauses().get(i);
            problems.add("WARN " + logged.warnings().get(i) + (t == null ? "" : " :: " + t));
        }
        assertEmpty(problems);
        assertEmpty(run.getPartialMetrics().stream().map(Metric::getId).toList());
    }
}
