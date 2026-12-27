package stau.metro.settings;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

/// The list of code that a project does not measure: its paths, and what changes when some are added or removed.
public class ExcludedCodeTest extends BasePlatformTestCase {

    public void testAPathIsFromTheProjectDirectory() {
        assertEquals("src/A.java", ExcludedCode.relativePath("/work/shop", "/work/shop/src/A.java"));
        assertEquals("../shared/src/A.java", ExcludedCode.relativePath("/work/shop", "/work/shared/src/A.java"));
        assertEquals("../../A.java", ExcludedCode.relativePath("/work/shop", "/A.java"));
        assertEquals("../shop2", ExcludedCode.relativePath("/work/shop", "/work/shop2"));
        assertEquals("../../data/A.java", ExcludedCode.relativePath("C:/work/shop", "C:/data/A.java"));
        assertNull("the project directory", ExcludedCode.relativePath("/work/shop", "/work/shop"));
        assertNull("one that contains it", ExcludedCode.relativePath("/work/shop", "/work"));
        assertNull("another drive", ExcludedCode.relativePath("C:/work/shop", "D:/work/shop/A.java"));
    }

    public void testTheListIsSortedAndHasEachTextOnce() {
        final ExcludedCode list = ExcludedCode.of(List.of("src/b", "src/a", "src/b"));

        assertEquals(List.of("src/a", "src/b"), list.patterns());
        assertEquals(ExcludedCode.of(List.of("src/a", "src/b")), list);
        assertEquals(List.of("src/a", "src/b", "src/c"), list.with(List.of("src/c", "src/a")).patterns());
        assertTrue(ExcludedCode.of(List.of()).isEmpty());
    }

    // The wider patterns stay: taking one away would measure more than what is asked for
    public void testAPathIsTakenAwayOnlyWithThePatternsThatSayJustIt() {
        final ExcludedCode list = ExcludedCode.of(List.of("src/legacy/**", "src/legacy", "**/legacy", "src/old"));

        final ExcludedCode without = list.without(List.of("src/legacy"));

        assertEquals(List.of("**/legacy", "src/old"), without.patterns());
        assertTrue(without.covers("src/legacy"));
        assertEquals(List.of("**/legacy"), without.covering("src/legacy/A.java"));
        assertEquals(List.of(), without.covering("src/A.java"));
    }

    public void testATextThatIsNotAPatternCoversNothingAndSaysWhy() {
        final ExcludedCode list = ExcludedCode.of(List.of("/src/legacy", "src/old"));

        assertEquals(List.of("/src/legacy"), list.invalid());
        assertFalse(list.covers("src/legacy"));
        assertNull(ExcludedCode.problemOf("src/old"));
        assertNotNull(ExcludedCode.problemOf("/src/legacy"));
        assertEquals("it stays until it is taken away", List.of("/src/legacy"),
                list.without(List.of("src/old")).patterns());
    }
}
