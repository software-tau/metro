package stau.metro.git;

import junit.framework.TestCase;

import java.util.List;

public class GitReferencesTest extends TestCase {

    public void testTheMainBranchIsTheDefault() {
        assertEquals("main", GitReferences.defaultReference(List.of("feature", "main", "master"), "feature"));
    }

    public void testMasterIsTheDefaultWhenThereIsNoMain() {
        assertEquals("master", GitReferences.defaultReference(List.of("feature", "master"), "feature"));
    }

    public void testALocalBranchComesBeforeItsRemoteOne() {
        assertEquals("main", GitReferences.defaultReference(List.of("origin/main", "main"), null));
        assertEquals("origin/main", GitReferences.defaultReference(List.of("origin/main", "feature"), "feature"));
    }

    public void testWithoutAMainLineTheDefaultIsAnotherBranchThanTheCurrentOne() {
        assertEquals("topic", GitReferences.defaultReference(List.of("feature", "topic"), "feature"));
    }

    public void testWithOnlyTheCurrentBranchThatIsTheDefault() {
        assertEquals("feature", GitReferences.defaultReference(List.of("feature"), "feature"));
    }

    public void testNoBranchesHaveNoDefault() {
        assertNull(GitReferences.defaultReference(List.of(), null));
        assertEquals(List.of(), GitReferences.defaultFirst(List.of(), null));
    }

    public void testTheDefaultComesFirstWithoutRepeats() {
        assertEquals(List.of("main", "a", "b"), GitReferences.defaultFirst(List.of("a", "main", "b"), "a"));
    }
}
