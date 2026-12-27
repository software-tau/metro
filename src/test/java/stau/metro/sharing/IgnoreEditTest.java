package stau.metro.sharing;

import com.intellij.openapi.util.io.FileUtil;
import junit.framework.TestCase;
import stau.metro.testutil.GitCommands;

import java.io.File;
import java.util.Arrays;
import java.util.List;

import static stau.metro.testutil.GitCommands.git;

/// The change of a `.gitignore` so that Git sees the files the team shares. What Git makes of the new text is checked
/// with Git.
public class IgnoreEditTest extends TestCase {

    private static final String BASELINE = "stau-metro-baseline.xml";
    private static final String PROFILES = "stau-metro-profiles.xml";

    public void testTheRulesItUnderstands() {
        for (final String pattern : List.of(".idea", ".idea/", "/.idea", "/.idea/", ".idea/*", "/.idea/*", ".idea/**",
                "**/.idea", "**/.idea/", "**/.idea/*")) {
            assertTrue(pattern, IgnoreEdit.understands(pattern));
        }
        for (final String pattern : List.of("*", ".*", ".idea*", "*.xml", ".idea/*.xml", ".idea/" + BASELINE,
                "app/.idea/", ".ideas/", "xidea", "/", "\\.idea/", ".idea/ ")) {
            assertFalse(pattern, IgnoreEdit.understands(pattern));
        }
    }

    // As the README explains. The .idea directories further down stay ignored, which .idea/* alone would undo
    public void testTheDirectoryBecomesItsContents() {
        assertEquals("""
                build/
                **/.idea/*
                !.idea/stau-metro-baseline.xml
                *.iml
                """, edited("""
                build/
                .idea/
                *.iml
                """, BASELINE));
        assertEquals("/.idea/*\n!.idea/" + BASELINE, edited("/.idea", BASELINE));
    }

    public void testOnlyTheMissingExceptionsAreAdded() {
        final String once = edited(".idea\n", BASELINE);
        assertEquals("**/.idea/*\n!.idea/" + BASELINE + "\n", once);
        assertEquals(once, edited(once, BASELINE));
        assertEquals("**/.idea/*\n!.idea/" + BASELINE + "\n!.idea/" + PROFILES + "\n",
                edited(once, BASELINE, PROFILES));
        assertEquals(".idea/*\n!.idea/codeStyles/\n!.idea/" + BASELINE + "\n*.iml",
                edited(".idea/*\n!.idea/codeStyles/\n*.iml", BASELINE));
    }

    // One of them left as it was would go on ignoring the directory
    public void testEveryRuleForTheDirectoryChanges() {
        assertEquals("""
                **/.idea/*
                build/
                /.idea/*
                !.idea/stau-metro-baseline.xml
                """, edited("""
                .idea/
                build/
                /.idea
                """, BASELINE));
    }

    // It has no effect there, before the rule
    public void testAnExceptionBeforeTheRuleDoesNotCount() {
        assertEquals("!.idea/" + BASELINE + "\n**/.idea/*\n!.idea/" + BASELINE + "\n",
                edited("!.idea/" + BASELINE + "\n.idea/\n", BASELINE));
    }

    public void testATextWithoutThoseRulesHasNoEdit() {
        assertNull(edited("", BASELINE));
        assertNull(edited("# .idea/\n*.xml\n", BASELINE));
    }

    public void testTheLineOfAnException() {
        final String text = edited("build/\n.idea/\n", BASELINE, PROFILES);
        assertEquals(2, IgnoreEdit.lineOf(text, BASELINE));
        assertEquals(3, IgnoreEdit.lineOf(text, PROFILES));
        assertEquals(0, IgnoreEdit.lineOf("build/\n", BASELINE));
    }

    // Git sees the file, and what was ignored before and is not the file stays ignored, at any depth
    public void testWhatGitMakesOfIt() throws Exception {
        final File directory = FileUtil.createTempDirectory("stau-metro-edit", null, true);
        try {
            git(directory.toPath(), "init", "-q");
            for (final String file : List.of(".idea/" + BASELINE, ".idea/" + PROFILES, ".idea/workspace.xml",
                    ".idea/dictionaries/words.xml", "app/.idea/workspace.xml", "app/.idea/" + BASELINE)) {
                GitCommands.write(directory.toPath(), file, "<project/>\n");
            }
            for (final String before : List.of(".idea\n", ".idea/\n", "**/.idea/\n", ".idea/  \n", ".idea/\n.idea\n",
                    ".idea/\n**/.idea/*\n", "!.idea/" + BASELINE + "\n.idea/\n")) {
                GitCommands.write(directory.toPath(), ".gitignore", before);
                assertEquals(before, List.of(".gitignore"), untracked(directory));

                GitCommands.write(directory.toPath(), ".gitignore", edited(before, BASELINE));

                assertEquals(before, List.of(".gitignore", ".idea/" + BASELINE), untracked(directory));
            }
        } finally {
            FileUtil.delete(directory);
        }
    }

    private static List<String> untracked(File directory) {
        return Arrays.asList(git(directory.toPath(), "ls-files", "--others", "--exclude-standard").split("\n"));
    }

    private static String edited(String text, String... fileNames) {
        return IgnoreEdit.edited(text, List.of(fileNames));
    }
}
