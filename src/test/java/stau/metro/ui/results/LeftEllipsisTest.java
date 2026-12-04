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
        assertEquals("…e(String)", LeftEllipsis.fit("com.galeon.ops.NewOp.execute(String)", 10, String::length));
    }

    public void testDotsInsideTheParametersAreNotCutPoints() {
        assertEquals("…java.util.List)", LeftEllipsis.fit("a.B.m(java.util.List)", 16, String::length));
    }

    public void testAKotlinExtensionKeepsItsName() {
        assertEquals("…ext(Int)", LeftEllipsis.fit("p.KKt.String.ext(Int)", 12, String::length));
    }

    public void testDotsInsideAQualifierAreNotCutPoints() {
        assertEquals("…Util [app.main]", LeftEllipsis.fit("com.acme.Util [app.main]", 17, String::length));
        assertEquals("…app.main]", LeftEllipsis.fit("com.acme.Util [app.main]", 10, String::length));
        assertEquals("…m() [app.main]", LeftEllipsis.fit("com.acme.Util.m() [app.main]", 16, String::length));
    }

    public void testNothingFits() {
        assertEquals("…", LeftEllipsis.fit("abc", 0, String::length));
    }
}
