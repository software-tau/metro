package stau.metro.git;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.sharing.IgnoreRule;
import stau.metro.testutil.GitCommands;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static stau.metro.testutil.GitCommands.git;

/// Which rule makes Git ignore a file, over repositories created with the `git` command.
public class GitRepositoryProviderTest extends BasePlatformTestCase {

    private static final String BASELINE = ".idea/stau-metro-baseline.xml";

    private final List<File> created = new ArrayList<>();
    private Path dir;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dir = repository("rules");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            created.forEach(FileUtil::delete);
        } finally {
            super.tearDown();
        }
    }

    private Path directory(String name) throws IOException {
        final File directory = FileUtil.createTempDirectory("stau-metro-" + name, null, true);
        created.add(directory);
        return directory.toPath();
    }

    private Path repository(String name) throws IOException {
        final Path directory = directory(name);
        git(directory, "init", "-q", "-b", "main");
        return directory;
    }

    private void write(String path, String text) {
        GitCommands.write(dir, path, text);
    }

    // The file does not have to exist, as the platform writes it later
    public void testTheRuleOfADirectory() throws Exception {
        write(".gitignore", "# The IDE\n\n.idea/\n");

        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 3, ".idea/"), ruleOf(BASELINE));
        assertFalse(Files.exists(dir.resolve(BASELINE)));
        assertNull(ruleOf("src/A.java"));
    }

    public void testNoRules() throws Exception {
        assertNull(ruleOf(BASELINE));
    }

    // Git reads a carriage return as part of the end of the line, leaves out the spaces after it and the mark of the
    // encoding before the first one
    public void testTheEndOfTheLineIsNotOfThePattern() throws Exception {
        write(".gitignore", "build/\r\n.idea/\r\n");
        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 2, ".idea/"), ruleOf(BASELINE));

        write(".gitignore", ".idea/   \n");
        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 1, ".idea/"), ruleOf(BASELINE));

        write(".gitignore", "\uFEFF.idea\n");
        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 1, ".idea"), ruleOf(BASELINE));
    }

    // With -v, Git also names the rule that keeps a file from being ignored
    public void testAnExceptionIsNotARuleThatIgnores() throws Exception {
        write(".gitignore", ".idea/*\n!" + BASELINE + "\n");

        assertNull(ruleOf(BASELINE));
        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 1, ".idea/*"), ruleOf(".idea/stau-metro-run.xml"));
    }

    // Git does not look inside a directory that it ignores
    public void testAnExceptionInsideAnIgnoredDirectoryHasNoEffect() throws Exception {
        write(".gitignore", ".idea/\n!" + BASELINE + "\n");

        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 1, ".idea/"), ruleOf(BASELINE));
    }

    public void testTheLastRuleDecides() throws Exception {
        write(".gitignore", ".idea/*\n!" + BASELINE + "\n*.xml\n");

        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 3, "*.xml"), ruleOf(BASELINE));
    }

    public void testANestedGitignore() throws Exception {
        write(".gitignore", "build/\n");
        write(".idea/.gitignore", "/workspace.xml\n/stau-metro-*.xml\n");

        assertEquals(new IgnoreRule(dir.resolve(".idea/.gitignore"), 2, "/stau-metro-*.xml"), ruleOf(BASELINE));
    }

    // The rules that only this computer has
    public void testTheRulesOutOfTheRepository() throws Exception {
        write(".git/info/exclude", ".idea/\n");
        final IgnoreRule exclude = ruleOf(BASELINE);
        assertEquals(new IgnoreRule(dir.resolve(".git/info/exclude"), 1, ".idea/"), exclude);
        assertFalse(exclude.isShared());

        write(".git/info/exclude", "");
        final Path global = GitCommands.write(directory("home"), "ignored", "*.iml\n.idea\n");
        git(dir, "config", "core.excludesFile", global.toString());
        final IgnoreRule rule = ruleOf(BASELINE);
        assertEquals(new IgnoreRule(global, 2, ".idea"), rule);
        assertFalse(rule.isShared());

        // The one of the repository goes before them
        write(".gitignore", "/.idea/\n");
        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 1, "/.idea/"), ruleOf(BASELINE));
        assertTrue(ruleOf(BASELINE).isShared());
    }

    public void testAFileUnderVersionControlIsNotIgnored() throws Exception {
        write(BASELINE, "<project/>\n");
        git(dir, "add", ".");
        write(".gitignore", ".idea/\n");

        assertNull(ruleOf(BASELINE));
        assertNotNull(ruleOf(".idea/stau-metro-run.xml"));
    }

    // The project is in a directory of the repository, whose rules are further up
    public void testAProjectInsideARepository() throws Exception {
        write(".gitignore", ".idea/\n");

        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 1, ".idea/"), ruleOf("services/shop/" + BASELINE));
        assertEquals(dir, new GitRepositoryProvider().repositoryOf(dir.resolve("services/shop/" + BASELINE)));
    }

    // Each file has the rules of the repository it is in, whatever the others say
    public void testEachRepositoryHasItsOwnRules() throws Exception {
        write(".gitignore", ".idea/\n");
        final Path other = repository("other");

        assertNotNull(ruleOf(BASELINE));
        assertNull(ruleOf(other.resolve(BASELINE)));
    }

    public void testASubmodule() throws Exception {
        final Path library = repository("library");
        GitCommands.write(library, "A.java", "class A {}\n");
        git(library, "add", ".");
        git(library, "commit", "-q", "-m", "first");
        git(dir, "submodule", "--quiet", "add", library.toUri().toString(), "library");
        write(".gitignore", ".idea/\n");
        final Path submodule = dir.resolve("library");

        assertEquals(submodule, new GitRepositoryProvider().repositoryOf(submodule.resolve(BASELINE)));
        assertNull(ruleOf(submodule.resolve(BASELINE)));

        // Its .git is a file, and its exclude is in the repository it is in
        GitCommands.write(dir, ".git/modules/library/info/exclude", ".idea\n");
        final IgnoreRule rule = ruleOf(submodule.resolve(BASELINE));
        assertNotNull(rule);
        assertEquals(dir.resolve(".git/modules/library/info/exclude").toRealPath(), rule.source().toRealPath());
    }

    public void testNamesWithSpacesAndAccents() throws Exception {
        write(".gitignore", "código fuente/\n");

        assertEquals(new IgnoreRule(dir.resolve(".gitignore"), 1, "código fuente/"),
                ruleOf("código fuente/" + BASELINE));
    }

    public void testAFileOutsideAnyRepositoryHasNoRule() throws Exception {
        final Path outside = directory("outside");

        assertNull(new GitRepositoryProvider().repositoryOf(outside.resolve(BASELINE)));
        assertNull(ruleOf(outside.resolve(BASELINE)));
    }

    // A repository that Git cannot read is no answer
    public void testAFailureIsNotAnAnswer() throws Exception {
        write(".git/HEAD", "damaged\n");

        try {
            ruleOf(BASELINE);
            fail("Git read a damaged repository");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("git check-ignore: exit code 128, "));
        }
    }

    public void testAProjectWithoutRepositoriesHasNoRemotes() {
        assertEquals(List.of(), new GitRepositoryProvider().remoteUrls(getProject()));
    }

    private IgnoreRule ruleOf(String path) throws Exception {
        return ruleOf(dir.resolve(path));
    }

    // Off the EDT, as the plugin asks
    private IgnoreRule ruleOf(Path file) throws Exception {
        final Object[] outcome = ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                return new Object[]{new GitRepositoryProvider().ignoreRuleOf(getProject(), file), null};
            } catch (IOException e) {
                return new Object[]{null, e};
            }
        }).get(60, TimeUnit.SECONDS);
        if (outcome[1] != null) {
            throw (IOException) outcome[1];
        }
        return (IgnoreRule) outcome[0];
    }
}
