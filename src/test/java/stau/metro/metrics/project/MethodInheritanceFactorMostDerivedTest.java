package stau.metro.metrics.project;

import stau.metro.testutil.MetricTestCase;

/// Which inherited versions of a method Method inheritance factor keeps, found on the benchmark corpus: only the
/// most-derived ones, where a version is dropped only by one declared in a subtype of its owner, and static methods,
/// which are hidden and not overridden, always.
public class MethodInheritanceFactorMostDerivedTest extends MetricTestCase {

    public void testARedeclarationInASubinterfaceWinsOverALibraryDefault() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I extends java.util.Iterator<String> { void remove(); }",
                "public interface J extends I {}").get("project");

        // I: remove (1 available); J: the remove of I, not the default one of Iterator (1 inherited of 1); hasNext,
        // next and forEachRemaining come from the library. 1/2
        assertEquals(1.0 / 2.0, mif, 1e-9);
    }

    public void testVersionsFromUnrelatedOwnersAreAllKept() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { int size(); }",
                "public abstract class Base { public int size() { return 0; } }",
                "public abstract class C extends Base implements I {}").get("project");

        // I: size; Base: size; C: both versions, neither owner being a subtype of the other
        // (2 inherited). 2/4
        assertEquals(2.0 / 4.0, mif, 1e-9);
    }

    public void testAnInterfaceMethodImplementedByEnumIsInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { boolean equals(Object o); }",
                "public enum E implements I { X }").get("project");

        // I: equals; E: the equals of I, which java.lang.Enum does not override as it does not implement I. 1/2
        assertEquals(1.0 / 2.0, mif, 1e-9);
    }

    public void testAHiddenStaticMethodIsStillInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public static void s() {} }",
                "public class Sub extends Base { public static void s() {} }").get("project");

        // Base: s; Sub: its own s and the hidden s of Base (1 inherited). 1/3
        assertEquals(1.0 / 3.0, mif, 1e-9);
    }
}
