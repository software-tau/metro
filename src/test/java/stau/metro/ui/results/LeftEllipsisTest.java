package stau.metro.ui.results;

import junit.framework.TestCase;

public class LeftEllipsisTest extends TestCase {

    public void testATextThatFitsIsKept() {
        assertEquals("a.B.m()", LeftEllipsis.fit("a.B.m()", 7, String::length));
    }

    public void testTheCutIsAfterADotWhenThatFits() {
        final String name = "com.galeon.ops.NewOp.execute(String)";
        assertEquals("…ops.NewOp.execute(String)", LeftEllipsis.fit(name, 26, String::length));
        assertEquals("…NewOp.execute(String)", LeftEllipsis.fit(name, 25, String::length));
    }

    public void testTheCutIsAtAnyCharacterWhenNoSegmentFits() {
        assertEquals("…eon", LeftEllipsis.fit("com-galeon", 4, String::length));
        assertEquals("…xecute(…)", LeftEllipsis.fit("com.galeon.ops.NewOp.execute(String)", 10, String::length));
    }

    // Cut at the start, "…ing, String, int)" does not say which method it is
    public void testAMethodKeepsItsNameBeforeItsParameters() {
        final String name = "com.acme.OrderService.describe(String, Object, int)";
        assertEquals("…describe(String, Object, int)", LeftEllipsis.fit(name, 30, String::length));
        assertEquals("…describe(String, Object, …)", LeftEllipsis.fit(name, 29, String::length));
        assertEquals("…describe(String, …)", LeftEllipsis.fit(name, 27, String::length));
        assertEquals("…describe(…)", LeftEllipsis.fit(name, 19, String::length));
        assertEquals("…escribe(…)", LeftEllipsis.fit(name, 11, String::length));
        assertEquals("describe(String, …)", LeftEllipsis.fit("describe(String, Object, int)", 20, String::length));
    }

    public void testTheTypeOfAParameterIsNotCutInside() {
        final String name = "A.m(Map<? extends K, List<V>>, (Int, Int) -> Unit, int[])";
        assertEquals("…m(Map<? extends K, List<V>>, (Int, Int) -> Unit, …)",
                LeftEllipsis.fit(name, 54, String::length));
        assertEquals("…m(Map<? extends K, List<V>>, …)", LeftEllipsis.fit(name, 50, String::length));
        assertEquals("…m(…)", LeftEllipsis.fit(name, 30, String::length));
    }

    public void testAMethodWithoutParametersHasNoneToCut() {
        assertEquals("…cute()", LeftEllipsis.fit("NewOp.execute()", 7, String::length));
        // a Kotlin name between backticks
        assertEquals("…(empty)()", LeftEllipsis.fit("ATest.is null (empty)()", 10, String::length));
        assertEquals("…is null (empty)(…)", LeftEllipsis.fit("ATest.is null (empty)(Int)", 19, String::length));
    }

    public void testDotsInsideTheParametersAreNotCutPoints() {
        assertEquals("…m(…)", LeftEllipsis.fit("a.B.m(java.util.List)", 16, String::length));
    }

    public void testAKotlinExtensionKeepsItsName() {
        assertEquals("…ext(Int)", LeftEllipsis.fit("p.KKt.String.ext(Int)", 12, String::length));
    }

    public void testDotsInsideAQualifierAreNotCutPoints() {
        assertEquals("…Util [app.main]", LeftEllipsis.fit("com.acme.Util [app.main]", 17, String::length));
        assertEquals("…app.main]", LeftEllipsis.fit("com.acme.Util [app.main]", 10, String::length));
        assertEquals("…m() [app.main]", LeftEllipsis.fit("com.acme.Util.m() [app.main]", 16, String::length));
        assertEquals("…m(…) [app.main]", LeftEllipsis.fit("com.acme.Util.m(int) [app.main]", 17, String::length));
    }

    public void testNothingFits() {
        assertEquals("…", LeftEllipsis.fit("abc", 0, String::length));
    }
}
