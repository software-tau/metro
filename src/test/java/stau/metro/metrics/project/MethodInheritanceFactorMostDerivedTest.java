package stau.metro.metrics.project;

import stau.metro.testutil.MetricTestCase;

/// Which inherited versions of a method Method inheritance factor keeps, by the rules of JLS 8.4.8: only the most-derived
/// ones, where a version is dropped by one declared in a subtype of its owner; those of the interfaces, only if the
/// class inherits no concrete method of that signature from its superclass; and a static method, only if neither the class
/// nor a nearer superclass hides it.
public class MethodInheritanceFactorMostDerivedTest extends MetricTestCase {

    public void testARedeclarationInASubinterfaceWinsOverALibraryDefault() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I extends java.util.Iterator<String> { void remove(); }",
                "public interface J extends I {}").get("project");

        // I: remove (1 available); J: the remove of I, not the default one of Iterator (1 inherited of 1); hasNext,
        // next and forEachRemaining come from the library. 1/2
        assertEquals(1.0 / 2.0, mif, 1e-9);
    }

    public void testAConcreteMethodOfTheSuperclassLeavesOutTheOneOfAnInterface() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { int size(); }",
                "public abstract class Base { public int size() { return 0; } }",
                "public abstract class C extends Base implements I {}").get("project");

        // I: size; Base: size; C: the size of Base, which implements the one of I (1 inherited). 1/3
        assertEquals(1.0 / 3.0, mif, 1e-9);
    }

    public void testAConcreteMethodOfTheSuperclassLeavesOutADefaultMethod() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { default int size() { return 1; } default int other() { return 1; } }",
                "public class Base { public int size() { return 0; } }",
                "public class Mid extends Base {}",
                "public class C extends Mid implements I {}").get("project");

        // I: size and other; Base: size; Mid: size (1 inherited); C: the size of Base and other (2 inherited). 3/6
        assertEquals(3.0 / 6.0, mif, 1e-9);
    }

    public void testAnAbstractMethodOfTheSuperclassAndTheOneOfAnInterfaceAreBothInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { int size(); }",
                "public abstract class Base { public abstract int size(); }",
                "public abstract class C extends Base implements I {}").get("project");

        // C: both abstract versions, neither owner being a subtype of the other (2 inherited). 2/4
        assertEquals(2.0 / 4.0, mif, 1e-9);
    }

    public void testAnAbstractRedeclarationInTheNearestSuperclassLeavesTheInterfaceOneInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { int size(); }",
                "public class Base { public int size() { return 0; } }",
                "public abstract class Mid extends Base { public abstract int size(); }",
                "public abstract class C extends Mid implements I {}").get("project");

        // I, Base and Mid: size each; C: the abstract size of Mid, which hides the concrete one of Base, and the one
        // of I (2 inherited). 2/5
        assertEquals(2.0 / 5.0, mif, 1e-9);
    }

    public void testVersionsOfTwoUnrelatedInterfacesAreBothKept() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { int size(); }",
                "public interface J { int size(); }",
                "public abstract class C implements I, J {}").get("project");

        // I: size; J: size; C: both (2 inherited). 2/4
        assertEquals(2.0 / 4.0, mif, 1e-9);
    }

    public void testAConcreteMethodThatTheClassDoesNotInheritLeavesTheInterfaceOneInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "package p; public class Base { int size() { return 0; } }",
                "package q; public interface I { int size(); }",
                "package q; public abstract class C extends p.Base implements I {}").get("project");

        // C does not inherit the size of Base, with package access of another package, but the one of I. 1/3
        assertEquals(1.0 / 3.0, mif, 1e-9);
    }

    public void testAMethodOfAnInterfaceThatEnumImplementsIsNotInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { boolean equals(Object o); }",
                "public enum E implements I { X }").get("project");

        // I: equals; E: the concrete equals of java.lang.Enum, of the library, so not the one of I. 0/1
        assertEquals(0.0, mif, 1e-9);
    }

    public void testAMethodOfAnInterfaceThatEveryRecordHasIsNotInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { String toString(); int hashCode(); boolean equals(Object o); int other(); }",
                "public abstract class A implements I {}",
                "public record R(int x) implements I { public int other() { return 1; } }").get("project");

        // I: 4; A: other of I (1 inherited), the rest of java.lang.Object; R: its own other, the rest of its own too. 1/6
        assertEquals(1.0 / 6.0, mif, 1e-9);
    }

    public void testAMethodOfAnInterfaceThatObjectImplementsIsInheritedByInterfacesOnly() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { boolean equals(Object o); }",
                "public interface J extends I {}",
                "public class C implements I {}").get("project");

        // I: equals; J: the equals of I (1 inherited), as an interface has no superclass; C: the one of
        // java.lang.Object, of the library. 1/2
        assertEquals(1.0 / 2.0, mif, 1e-9);
    }

    public void testAHiddenStaticMethodIsNotInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public static void s() {} }",
                "public class Sub extends Base { public static void s() {} }").get("project");

        // Base: s; Sub: its own s, which hides the one of Base. 0/2
        assertEquals(0.0, mif, 1e-9);
    }

    public void testAStaticMethodHiddenByANearerSuperclassIsNotInherited() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public static void s() {} public static void t() {} }",
                "public class Mid extends Base { public static void s() {} }",
                "public class Sub extends Mid {}").get("project");

        // Base: s and t; Mid: its s and the t of Base (1 inherited); Sub: the s of Mid, which hides the one of Base, and
        // the t of Base (2 inherited). 3/6
        assertEquals(3.0 / 6.0, mif, 1e-9);
    }

    public void testAnOverloadDoesNotHideAStaticMethod() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public static void s(java.util.List<String> a) {} public static void Sub() {} }",
                "public class Sub extends Base { public static void s(int a) {} public Sub() {} }").get("project");

        // Base: two; Sub: its s(int), its constructor, which is no method Sub(), and both of Base (2 inherited). 2/6
        assertEquals(2.0 / 6.0, mif, 1e-9);
    }

    // The accessor that a record has without writing it is a method of the record (JLS 8.10.3)
    public void testARecordDoesNotInheritTheMethodThatItsAccessorImplements() {
        final double mif = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { int x(); int y(); default int sum() { return x() + y(); } }",
                "public record R(int x, int y) implements I { public int y() { return y; } }").get("project");

        // I: x, y and sum; R: the y that it writes and the sum of I (1 inherited). 1/5
        assertEquals(1.0 / 5.0, mif, 1e-9);
    }
}
