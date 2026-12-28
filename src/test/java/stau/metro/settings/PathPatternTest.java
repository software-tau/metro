package stau.metro.settings;

import org.junit.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/// What the paths of the list of code that is not measured cover, and which texts are not paths of it.
public class PathPatternTest {

    private static boolean covers(String pattern, String path) {
        assertNull(pattern, PathPattern.problemOf(pattern));
        return PathPattern.of(pattern).covers(PathPattern.split(path));
    }

    private static void assertCovers(String pattern, String... paths) {
        for (String path : paths) {
            assertTrue(pattern + " covers " + path, covers(pattern, path));
        }
    }

    private static void assertLeaves(String pattern, String... paths) {
        for (String path : paths) {
            assertFalse(pattern + " covers " + path, covers(pattern, path));
        }
    }

    @Test
    public void aDirectoryCoversItselfAndEverythingBelowIt() {
        for (String pattern : List.of("src/legacy", "src/legacy/", "./src/legacy", " src/legacy ", "src/legacy/**",
                "src/legacy/**/**")) {
            assertCovers(pattern, "src/legacy", "src/legacy/A.java", "src/legacy/a/b/C.kt");
            assertLeaves(pattern, "src", "src/A.java", "src/legacy2/A.java", "src/legacyA.java", "main/src/legacy/A.java");
        }
    }

    @Test
    public void aFileCoversItselfAlone() {
        assertCovers("src/a/A.java", "src/a/A.java");
        assertLeaves("src/a/A.java", "src/a/AB.java", "src/a", "src/a/A.jav", "a/A.java");
    }

    @Test
    public void anAsteriskStandsForAnyCharactersOfAName() {
        assertCovers("src/*Test.java", "src/ATest.java", "src/Test.java");
        assertLeaves("src/*Test.java", "src/a/ATest.java", "src/ATest.kt", "src/ATests.java");
        assertCovers("*/generated", "core/generated/A.java");
        assertLeaves("*/generated", "generated/A.java", "a/core/generated/A.java");
        assertCovers("src/a*b*c", "src/abc", "src/aXbXbc/A.java");
        assertLeaves("src/a*b*c", "src/ac", "src/abcd");
        assertCovers("*", "A.java", "src/a/A.java");
    }

    @Test
    public void twoAsterisksStandForAnyDirectories() {
        assertCovers("**/generated", "generated/A.java", "a/generated/A.java", "a/b/c/generated/d/A.java");
        assertLeaves("**/generated", "a/generated2/A.java", "generated.java");
        assertCovers("src/**/test/*.java", "src/test/A.java", "src/a/b/test/A.java", "src/test/a/test/A.java");
        assertLeaves("src/**/test/*.java", "src/test/a/A.java", "src/test/A.kt", "test/A.java");
        assertCovers("**/a/**/b", "a/b", "x/a/y/a/z/b/C.java");
        assertLeaves("**/a/**/b", "b/a", "x/a/y");
        assertCovers("**/*Dto.kt", "OrderDto.kt", "a/b/OrderDto.kt");
        assertCovers("**", "A.java", "a/b/A.java", "../shared/A.java");
    }

    @Test
    public void upperAndLowerCaseAreDifferentOnEveryMachine() {
        assertLeaves("src/Legacy", "src/legacy/A.java");
        assertLeaves("**/*DTO.java", "src/OrderDto.java");
    }

    @Test
    public void aModuleOutsideTheProjectDirectoryIsNamedFromIt() {
        assertCovers("../shared", "../shared/src/A.java");
        assertCovers("../../libs/*/legacy", "../../libs/core/legacy/A.java");
        assertLeaves("../shared", "shared/A.java", "../../shared/A.java");
        // only ** goes there without saying so
        assertCovers("**/generated", "../shared/generated/A.java");
        assertCovers("../**/generated", "../shared/generated/A.java");
        assertLeaves("../**/generated", "generated/A.java");
        assertLeaves("*/shared", "../shared/A.java");
    }

    @Test
    public void everythingElseIsLiteral() {
        assertCovers("src/a?b", "src/a?b/A.java");
        assertLeaves("src/a?b", "src/aXb/A.java");
        assertLeaves("src/[ab]", "src/a/A.java");
        assertCovers("src/a.b+c", "src/a.b+c/A.java");
        assertLeaves("src/a.b", "src/aXb/A.java");
        assertCovers("!src", "!src/A.java");
    }

    @Test
    public void theTextsThatAreNotPathsOfTheListSayWhy() {
        assertProblem(PathPattern.Problem.BLANK, "", "  ");
        assertProblem(PathPattern.Problem.ABSOLUTE, "/", "/src", "//src", "C:/src", "c:\\src", "/**/src");
        assertProblem(PathPattern.Problem.BACKSLASH, "src\\legacy");
        assertProblem(PathPattern.Problem.NAME, "src//legacy", "src/./legacy", "src/../legacy", "**/../legacy", "src/..",
                "src//");
        assertProblem(PathPattern.Problem.ASTERISKS, "src/**generated", "src/generated**/a", "***");
        assertProblem(PathPattern.Problem.PROJECT, ".", "./", "..", "../..", "../");
    }

    private static void assertProblem(PathPattern.Problem problem, String... texts) {
        for (String text : texts) {
            assertEquals("\"" + text + "\"", problem, PathPattern.problemOf(text));
        }
    }

    @Test
    public void aPatternSaysJustAPathOrMore() {
        final String[] legacy = PathPattern.split("src/legacy");
        for (String pattern : List.of("src/legacy", "src/legacy/", "src/legacy/**", "./src/legacy")) {
            assertTrue(pattern, PathPattern.of(pattern).isOf(legacy));
        }
        for (String pattern : List.of("src", "src/legacy/a", "**/legacy", "src/*", "**")) {
            assertFalse(pattern, PathPattern.of(pattern).isOf(legacy));
        }
    }

    // As many as a large project has, over patterns made to go back
    @Test
    public void tenThousandFilesAreMatchedFast() {
        final ExcludedCode list = ExcludedCode.of(List.of("**/a/**/a/**/a/**/b", "**/*a*a*a*a*a*b", "src/legacy",
                "**/generated", "modules/*/build", "**/*Generated.java"));
        final String path = "a/".repeat(30) + "a".repeat(40) + ".java";
        final long start = System.nanoTime();
        int covered = 0;
        for (int i = 0; i < 10_000; i++) {
            covered += list.covers("module" + i + "/" + path) ? 1 : 0;
        }
        final Duration time = Duration.ofNanos(System.nanoTime() - start);

        assertEquals(0, covered);
        if (time.compareTo(Duration.ofSeconds(5)) > 0) {
            fail("10,000 files took " + time);
        }
    }

    // The file of the project cannot be saved with it
    @Test
    public void aCharacterThatXmlDoesNotAllowIsNotOfAPath() {
        assertEquals(PathPattern.Problem.CHARACTER, PathPattern.problemOf("src/le\u000Bgacy"));
        assertNull(PathPattern.problemOf("src/a\uD83D\uDE00/\u00F1"));
    }
}
