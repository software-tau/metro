package stau.metro.ui.map;

import junit.framework.TestCase;

import java.util.List;

/// With a font whose characters are all of the same width, one
public class MapLabelTest extends TestCase {

    private static List<String> lines(String name, String value, int width, int rows) {
        return new MapLabel(width, width, String::length).lines(name, value, rows);
    }

    public void testANameThatFitsIsWholeAndHasItsValueBelow() {
        assertEquals(List.of("MapUtils", "WMC 160"), lines("MapUtils", "WMC 160", 8, 5));
        assertEquals(List.of("MapUtils"), lines("MapUtils", null, 8, 5));
    }

    public void testANameGoesOnInTheNextLineAtItsCapitalLetters() {
        assertEquals(List.of("Abstract", "Patricia", "Trie", "WMC 184"),
                lines("AbstractPatriciaTrie", "WMC 184", 9, 5));
        assertEquals(List.of("Abstract", "PatriciaTrie"), lines("AbstractPatriciaTrie", null, 12, 5));
        assertEquals(List.of("LRU", "Map"), lines("LRUMap", null, 5, 2));
        assertEquals(List.of("Flat3", "Map"), lines("Flat3Map", null, 6, 2));
    }

    // The value is what the color is about: the name has the lines that are left
    public void testTheLastLineOfALongNameHasAnEllipsisAndTheValueKeepsItsOwn() {
        assertEquals(List.of("Abstract", "Patrici…", "WMC 184"), lines("AbstractPatriciaTrie", "WMC 184", 8, 3));
        assertEquals(List.of("Concurre…", "WMC 69"), lines("ConcurrentReferenceMap", "WMC 69", 9, 4));
    }

    public void testANameThatWouldSayTooLittleIsNotWritten() {
        assertEquals(List.of(), lines("ConcurrentReferenceMap", null, 6, 4));
        assertEquals(List.of("Concur…"), lines("ConcurrentReferenceMap", null, 7, 4));
        assertEquals("the value says more than Conc…", List.of("CC 9"),
                lines("ConcurrentReferenceMap", "CC 9", 5, 4));
    }

    public void testAShortNameIsWrittenWhole() {
        assertEquals(List.of("Bag"), lines("Bag", null, 3, 1));
        assertEquals(List.of(), lines("Bag", null, 2, 1));
    }

    public void testTheNumberIsAloneWhereTheAbbreviationDoesNotFit() {
        assertEquals(List.of("LRU", "Map", "184"), lines("LRUMap", "WMC 184", 5, 3));
        assertEquals("12.5 % in Spanish is one word", List.of("LRUMap", "12,5\u00a0%"),
                lines("LRUMap", "MHF 12,5\u00a0%", 6, 2));
        assertEquals(List.of("Bag"), lines("Bag", "WMC 1,184", 3, 2));
    }

    // The hot spots are of several metrics: a "4" alone is of none
    public void testANumberIsNotAloneInItsRectangleWithoutItsMetric() {
        assertEquals(List.of(), lines("StaticBucketMap", "WMC 4", 4, 3));
        assertEquals(List.of("CBO 4"), lines("StaticBucketMap", "CBO 4", 5, 3));
        assertEquals(List.of("4"), lines("StaticBucketMap", "4", 4, 3));
    }

    // One line for two things: the name, and the value where the name does not say enough
    public void testWithOneLineTheNameComesFirst() {
        assertEquals(List.of("MapUtils"), lines("MapUtils", "WMC 160", 8, 1));
        assertEquals(List.of("MapUti…"), lines("MapUtils", "WMC 160", 7, 1));
        assertEquals(List.of("CBO 55"), lines("MapUtils", "CBO 55", 6, 1));
        assertEquals(List.of("160"), lines("MapUtils", "160", 4, 1));
        assertEquals(List.of(), lines("MapUtils", "WMC 160", 8, 0));
    }

    // The mark of a warning is at the end of the first line
    public void testTheFirstLineCanBeShorterThanTheOthers() {
        final MapLabel label = new MapLabel(6, 8, String::length);
        assertEquals(List.of("Map", "Utils", "WMC 160"), label.lines("MapUtils", "WMC 160", 3));
        assertEquals(List.of("160"), label.lines("ConcurrentReferenceMap", "160", 1));
    }

    // All the methods of a file start with the same class
    public void testAMethodIsKnownByItsOwnNameWhereTheOneOfItsClassDoesNotFit() {
        assertEquals(List.of("Trie.put(K, V)"), lines("Trie.put(K, V)", null, 14, 1));
        assertEquals(List.of("Patricia", "Trie.put", "(K, V)"), lines("PatriciaTrie.put(K, V)", null, 9, 3));
        assertEquals(List.of("…put(K, V)"), lines("PatriciaTrie.put(K, V)", null, 10, 1));
        assertEquals(List.of("…put(…)"), lines("PatriciaTrie.put(K, V)", null, 8, 1));
        assertEquals(List.of("…size()"), lines("PatriciaTrie.size()", null, 8, 1));
        assertEquals(List.of("…TrieEntry"), lines("AbstractPatriciaTrie.TrieEntry", null, 10, 1));
    }

    // "…mparators" is of no word
    public void testTheTitleOfAPackageIsItsLastPartsOrTheStartOfTheLastOne() {
        final String name = "org.apache.commons.comparators";
        assertEquals(name, MapLabel.packageTitle(name, 30, String::length));
        assertEquals("…commons.comparators", MapLabel.packageTitle(name, 20, String::length));
        assertEquals("…comparators", MapLabel.packageTitle(name, 12, String::length));
        assertEquals("comparat…", MapLabel.packageTitle(name, 9, String::length));
        assertEquals("queue", MapLabel.packageTitle("queue", 5, String::length));
    }

    public void testTheParametersOfAMethodDoNotFillTheRectangle() {
        assertEquals(List.of("…putAll(…)"), lines("Trie.putAll(Map<? extends K, V>, int)", null, 10, 9));
    }

    public void testTheTitleOfAFileLosesItsExtensionFirst() {
        assertEquals("LinkedMap.java", MapLabel.fileTitle("LinkedMap.java", 14, String::length));
        assertEquals("LinkedMap", MapLabel.fileTitle("LinkedMap.java", 13, String::length));
        assertEquals("Linked…", MapLabel.fileTitle("LinkedMap.java", 7, String::length));
        assertEquals("Utils.kt (main…", MapLabel.fileTitle("Utils.kt (main/kotlin)", 15, String::length));
    }

    public void testATextThatDoesNotFitIsCutWithAnEllipsis() {
        assertEquals("CollectionUtils", MapLabel.cutEnd("CollectionUtils", 15, String::length));
        assertEquals("Collectio…", MapLabel.cutEnd("CollectionUtils", 10, String::length));
        assertEquals("", MapLabel.cutEnd("CollectionUtils", 1, String::length));
    }
}
