package stau.metro.ui.results;

import junit.framework.TestCase;
import stau.metro.ui.results.RowExpansion.Opening;

import java.util.Set;

/// Which rows of the Summary are open, as the user left them or while a filter is on.
public class RowExpansionTest extends TestCase {

    public void testClassesStartClosedAndPackagesOpen() {
        final RowExpansion expansion = new RowExpansion(Set.of("p.Open"));
        assertTrue(expansion.isOpen("p.Open", false, false));
        assertFalse(expansion.isOpen("p.Closed", false, true));
        assertTrue(expansion.isOpen("PACKAGE p", true, true));

        expansion.setOpen("PACKAGE p", true, false);
        expansion.setOpen("p.Closed", false, true);
        assertFalse(expansion.isOpen("PACKAGE p", true, true));
        assertTrue(expansion.isOpen("p.Closed", false, true));
        assertEquals(Set.of("p.Open", "p.Closed"), expansion.openClasses());
    }

    public void testAFilterOpensWhatItFindsAndLeavesTheRestAsItWas() {
        final RowExpansion expansion = new RowExpansion(Set.of("p.Open"));
        expansion.setOpen("PACKAGE p", true, false);

        expansion.setOpening(Opening.FOUND);
        assertTrue("only for its methods", expansion.isOpen("p.Found", false, true));
        assertFalse("a hot spot itself, which is seen", expansion.isOpen("p.Class", false, false));
        assertTrue(expansion.isOpen("p.Open", false, false));
        assertTrue(expansion.isOpen("PACKAGE p", true, true));
        expansion.setOpen("p.Found", false, false);
        expansion.setOpen("p.Class", false, true);
        assertFalse(expansion.isOpen("p.Found", false, true));

        expansion.setOpening(Opening.ALL);
        assertFalse("what the user did while a filter is on stays", expansion.isOpen("p.Found", false, true));
        assertTrue(expansion.isOpen("p.Other", false, false));

        expansion.setOpening(Opening.AS_LEFT);
        assertFalse(expansion.isOpen("PACKAGE p", true, true));
        assertFalse(expansion.isOpen("p.Class", false, false));
        assertEquals(Set.of("p.Open"), expansion.openClasses());
    }
}
