package stau.metro.metrics;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.testutil.GoldenFiles;
import stau.metro.testutil.GoldenRun;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;

/**
 * Pins every value of every registered metric over a project made of the Java constructs whose traversal rules matter:
 * which methods and classes get a row (anonymous classes, enum constant bodies, local types, lambdas, nested classes)
 * and what each metric counts inside them, to golden/traversal-rules.txt (same format as all-metric-values.txt).
 */
public class TraversalRulesGoldenTest extends LightJavaCodeInsightFixtureTestCase {

    private void addFixture() {
        final VirtualFile src = myFixture.getTempDirFixture().getFile("");
        // a file header comment; anonymous classes and lambdas in field initializers, initializer blocks
        VfsTestUtil.createFile(src, "tr/Fields.java", """
                // header of the file
                package tr;

                import java.util.function.Supplier;

                /** Holds anonymous classes and lambdas in initializers. */
                public class Fields {
                    // TODO split the initializers
                    private final Runnable task = new Runnable() {
                        int ticks;
                        /** Ticks. */
                        public void run() {
                            for (int i = 0; i < 3; i++) { ticks += i; }
                        }
                        int total() { return ticks; }
                    };
                    private final Supplier<Runnable> maker = () -> {
                        return new Runnable() {
                            public void run() { System.out.println(String.valueOf(1)); }
                        };
                    };
                    static int counter;
                    {
                        // instance initializer
                        Runnable r = new Runnable() {
                            public void run() { counter++; }
                        };
                        r.run();
                    }
                    static {
                        Runnable s = new Runnable() {
                            public void run() { counter--; }
                        };
                        s.run();
                    }
                    /** Uses the fields. */
                    int use() {
                        task.run();
                        maker.get().run();
                        return (int) (counter + 1L);
                    }
                }
                """);
        // an enum with constant bodies, a record with a compact constructor
        VfsTestUtil.createFile(src, "tr/Op.java", """
                package tr;
                /** Operations. */
                public enum Op {
                    /** Adds. */
                    ADD {
                        int apply(int a, int b) { return a + b; }
                    },
                    // TODO more operations
                    MUL {
                        int apply(int a, int b) {
                            int r = 0;
                            for (int i = 0; i < b; i++) { r += a; }
                            return r;
                        }
                        int neutral() { return 1; }
                    };
                    abstract int apply(int a, int b);
                    int neutral() { return 0; }
                    static Op of(char c) { return c == '+' ? ADD : MUL; }
                }
                """);
        VfsTestUtil.createFile(src, "tr/Point.java", """
                package tr;
                /** A point. */
                public record Point(int x, int y) {
                    // compact constructor
                    public Point {
                        if (x < 0) { throw new IllegalArgumentException("x"); }
                    }
                    double norm() { return Math.sqrt(x * x + y * y); }
                }
                """);
        // local types, an anonymous class and a lambda inside a method; nested classes at two levels
        VfsTestUtil.createFile(src, "tr/Locals.java", """
                package tr;
                import java.util.function.IntUnaryOperator;
                /** Types declared inside methods and inside classes. */
                public class Locals {
                    /** Outer method. */
                    int run(int n) {
                        // local types
                        class Local {
                            int z;
                            int twice() { return z * 2; }
                        }
                        interface LocalShape { double area(); default double half() { return area() / 2; } }
                        record LocalPair(int a, int b) { int sum() { return a + b; } }
                        enum LocalMode { ON, OFF; boolean on() { return this == ON; } }
                        Runnable r = new Runnable() {
                            public void run() {
                                for (int i = 0; i < 2; i++) { System.out.println(i); }
                                return;
                            }
                        };
                        IntUnaryOperator f = x -> {
                            return x + 1;
                        };
                        for (int i = 0; i < n; i++) { n += f.applyAsInt(i); }
                        return new Local().twice() + new LocalPair(1, 2).sum() + (int) (n > 0 ? 1 : 0);
                    }
                    /** First level. */
                    static class Level1 {
                        // TODO flatten
                        int one;
                        /** Level one method. */
                        int get() { return one; }
                        /** Second level. */
                        class Level2 {
                            // inner comment
                            int two;
                            /** Level two method. */
                            int twice() { return two * 2; }
                        }
                    }
                }
                """);
        // an interface with abstract, default, static and private methods, constants, a nested interface, an annotation type
        VfsTestUtil.createFile(src, "tr/Shape.java", """
                package tr;
                /** A shape. */
                public interface Shape<T extends Number> {
                    /** The sides. */
                    int SIDES = 4;
                    double area();
                    T size();
                    default double half() { return helper(area()); }
                    static Shape<Integer> unit() { return null; }
                    private double helper(double d) { return d / 2; }
                    /** Nested. */
                    interface Visitor { void visit(Shape<?> s); }
                }
                """);
        VfsTestUtil.createFile(src, "tr/Tag.java", """
                package tr;
                /** An annotation type. */
                public @interface Tag {
                    String name() default "";
                    int level() default 1;
                }
                """);
        // an abstract class, a subclass that implements and overrides, a generic class and a generic method
        VfsTestUtil.createFile(src, "tr/Base.java", """
                package tr;
                /** Base. */
                public abstract class Base {
                    protected abstract int size();
                    abstract String label();
                    /** Describes. */
                    public String describe() { return label() + size(); }
                }
                """);
        VfsTestUtil.createFile(src, "tr/Impl.java", """
                package tr;
                public class Impl extends Base {
                    protected int size() { return 1; }
                    String label() { return "impl"; }
                    @Override public String describe() { return super.describe() + "!"; }
                }
                """);
        VfsTestUtil.createFile(src, "tr/Pair.java", """
                package tr;
                import java.util.List;
                public class Pair<A, B extends Comparable<B>> {
                    private A first;
                    private B second;
                    A first() { return first; }
                    <R> R pick(List<R> items, int i) {
                        if (items.isEmpty()) { return null; }
                        return items.get(i);
                    }
                }
                """);
        // a test class with a fake @Test annotation and an assertEquals call
        VfsTestUtil.createFile(src, "org/junit/jupiter/api/Test.java", """
                package org.junit.jupiter.api;
                public @interface Test { }
                """);
        VfsTestUtil.createFile(src, "tr/ImplTest.java", """
                package tr;
                import org.junit.jupiter.api.Test;
                class ImplTest {
                    @Test void describes() { assertEquals("impl1!", new Impl().describe()); }
                    static void assertEquals(String a, String b) { }
                }
                """);
    }

    public void testEveryValueMatchesGolden() throws IOException {
        addFixture();
        final List<Metric> metrics = CatalogTestSupport.builtInMetrics().stream()
                .sorted(Comparator.comparing(Metric::getId))
                .toList();
        GoldenFiles.check("traversal-rules.txt", GoldenRun.lines(GoldenRun.calculateAll(getProject(), metrics)));
    }
}
