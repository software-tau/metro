package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.function.Predicate;

public class NameFilterTest extends BasePlatformTestCase {

    public void testAPartOfTheNameMatchesInAnyCase() {
        final Predicate<String> filter = NameFilter.of("order");

        assertTrue(filter.test("com.acme.OrderService"));
        assertTrue(filter.test("com.acme.Reorder"));
        assertTrue(filter.test("COM.ACME.ORDER"));
        assertFalse(filter.test("com.acme.Customer"));
    }

    public void testTheInitialsOfTheHumpsMatch() {
        final Predicate<String> filter = NameFilter.of("os");

        assertTrue(filter.test("OrderService"));
        assertTrue(filter.test("com.acme.OrderService"));
        assertFalse(filter.test("CustomerFactory"));
    }

    public void testSpecialCharactersOfTheNameAreTakenAsTheyAre() {
        assertTrue(NameFilter.of("a.m()").test("A.m()"));
        assertTrue(NameFilter.of("m(int)").test("A.m(int)"));
        assertFalse(NameFilter.of("m(int)").test("A.m(long)"));
    }
}
