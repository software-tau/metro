package stau.metro.cli;

import junit.framework.TestCase;
import stau.metro.i18n.MetroBundle;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CommandOptionsTest extends TestCase {

    private static CommandOptions parse(String... args) {
        return CommandOptions.parse(List.of(args), name -> null);
    }

    private static CommandOptions parseIn(Map<String, String> environment, String... args) {
        return CommandOptions.parse(List.of(args), environment::get);
    }

    private static final Map<String, String> GITHUB = Map.of("GITHUB_SERVER_URL", "https://github.com",
            "GITHUB_REPOSITORY", "acme/shop", "GITHUB_SHA", "0123abc");

    // The message names what was wrong, in either language
    private static void assertUsageError(String expectedInMessage, String... args) {
        try {
            parse(args);
            fail("No usage error for " + List.of(args));
        } catch (UsageException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedInMessage));
        }
    }

    public void testDefaults() {
        final CommandOptions options = parse("project");

        assertEquals("project", options.project());
        assertEquals(CommandOptions.DEFAULT_PROFILE, options.profile());
        assertEquals(CommandOptions.Scope.PROJECT, options.scope());
        assertNull(options.changedSince());
        assertEquals(List.of(), options.outputs());
        assertNull(options.baseline());
        assertFalse(options.failOnWarnings());
        assertFalse(options.failOnIncomplete());
        assertFalse(options.updateBaseline());
        assertFalse(options.pruneBaseline());
        assertEquals(CommandOptions.DEFAULT_TIMEOUT_MINUTES, options.timeoutMinutes());
        assertNull(options.linkBase());
        assertFalse(options.help());
    }

    // MTR-184
    public void testLinkBase() {
        assertEquals("https://github.com/acme/shop/blob/abc", parse("p", "--link-base",
                "https://github.com/acme/shop/blob/abc").linkBase());
        assertEquals("https://example.com/x", parse("--link-base=https://example.com/x//", "p").linkBase());
        assertEquals("http://localhost:8080/x", parse("p", "--link-base=http://localhost:8080/x").linkBase());
        assertTrue(parse("p", "--link-base", "https://a.b/c").linkBaseGiven());
        assertTrue(parse("p", "--link-base", "none").linkBaseGiven());
        assertFalse(parse("p").linkBaseGiven());
        assertFalse(parseIn(GITHUB, "p").linkBaseGiven());
        assertNull(parse("p", "--link-base", "none").linkBase());
        assertUsageError("--link-base", "p", "--link-base");
        assertUsageError("--link-base", "p", "--link-base=");
        assertUsageError("--link-base", "p", "--link-base", "https://a.b/c", "--link-base=none");
        assertUsageError("blob/abc", "p", "--link-base", "blob/abc");
        assertUsageError("ftp://x/y", "p", "--link-base", "ftp://x/y");
        assertUsageError("https://", "p", "--link-base", "https://");
        assertUsageError("https://a b", "p", "--link-base", "https://a b");
        assertUsageError("?a=b", "p", "--link-base=http://localhost/x?a=b");
        assertUsageError("#frag", "p", "--link-base=https://a.b/c#frag");
        assertUsageError("https://ñ.b/c", "p", "--link-base", "https://ñ.b/c");
        assertUsageError("https://a.b/c\u00A0d", "p", "--link-base", "https://a.b/c\u00A0d");
    }

    public void testLinkBaseFromTheEnvironmentOfGitHubActions() {
        assertEquals("https://github.com/acme/shop/blob/0123abc", parseIn(GITHUB, "p").linkBase());
        final Map<String, String> enterprise = new HashMap<>(GITHUB);
        enterprise.put("GITHUB_SERVER_URL", "https://git.example.com/");
        assertEquals("https://git.example.com/acme/shop/blob/0123abc", parseIn(enterprise, "p").linkBase());
    }

    public void testTheOptionOverridesTheEnvironment() {
        assertEquals("https://x.io/y", parseIn(GITHUB, "p", "--link-base", "https://x.io/y").linkBase());
        assertNull(parseIn(GITHUB, "p", "--link-base", "none").linkBase());
    }

    // All three variables are needed, and not empty
    public void testWithoutAllTheVariablesThereIsNoLinkBase() {
        for (String missing : GITHUB.keySet()) {
            final Map<String, String> environment = new HashMap<>(GITHUB);
            environment.remove(missing);
            assertNull(missing, parseIn(environment, "p").linkBase());
            environment.put(missing, "");
            assertNull(missing, parseIn(environment, "p").linkBase());
        }
        final Map<String, String> odd = new HashMap<>(GITHUB);
        odd.put("GITHUB_SERVER_URL", "not a url");
        assertNull(parseIn(odd, "p").linkBase());
    }

    // The environment is not read when the usage is asked for
    public void testHelpIgnoresTheEnvironment() {
        assertNull(parseIn(GITHUB, "--help").linkBase());
    }

    public void testTimeout() {
        assertEquals(5, parse("p", "--timeout", "5").timeoutMinutes());
        assertEquals(90, parse("--timeout=90", "p").timeoutMinutes());
        assertUsageError("0", "p", "--timeout", "0");
        assertUsageError("-1", "p", "--timeout", "-1");
        assertUsageError("1.5", "p", "--timeout=1.5");
        assertUsageError("ten", "p", "--timeout", "ten");
        assertUsageError("99999999999", "p", "--timeout", "99999999999");
        assertUsageError("--timeout", "p", "--timeout");
        assertUsageError("--timeout", "p", "--timeout=");
        assertUsageError("--timeout", "p", "--timeout", "5", "--timeout=6");
    }

    public void testChangedSince() {
        assertEquals("origin/main", parse("p", "--changed-since", "origin/main").changedSince());
        assertEquals("v1.2^", parse("--changed-since=v1.2^", "p").changedSince());
        final CommandOptions within = parse("p", "--changed-since", "main", "--scope", "module:app");
        assertEquals("main", within.changedSince());
        assertEquals(new CommandOptions.Scope(CommandOptions.Scope.Kind.MODULE, "app"), within.scope());
        assertUsageError("--changed-since", "p", "--changed-since");
        assertUsageError("--changed-since", "p", "--changed-since=");
        assertUsageError("--changed-since", "p", "--changed-since", "--fail-on-warnings");
        assertUsageError("--changed-since", "p", "--changed-since", "main", "--changed-since=develop");
    }

    public void testEveryOptionInAnyOrder() {
        final CommandOptions options = parse("--fail-on-warnings", "--profile", "complexity", "dir",
                "--scope=module:app", "--output", "out/m.csv", "--output=out/m.met", "--baseline", "base.met");

        assertEquals("dir", options.project());
        assertEquals("complexity", options.profile());
        assertEquals(new CommandOptions.Scope(CommandOptions.Scope.Kind.MODULE, "app"), options.scope());
        assertEquals(List.of(new CommandOptions.Output("out/m.csv", OutputFormat.CSV),
                new CommandOptions.Output("out/m.met", OutputFormat.SNAPSHOT)), options.outputs());
        assertEquals("base.met", options.baseline());
        assertTrue(options.failOnWarnings());
    }

    // MTR-164
    public void testFailOnIncomplete() {
        final CommandOptions options = parse("p", "--fail-on-incomplete");
        assertTrue(options.failOnIncomplete());
        assertFalse(options.failOnWarnings());
        final CommandOptions both = parse("--fail-on-warnings", "--fail-on-incomplete", "p");
        assertTrue(both.failOnIncomplete());
        assertTrue(both.failOnWarnings());
        assertUsageError("--fail-on-incomplete", "p", "--fail-on-incomplete=true");
        assertUsageError("--fail-on-incomplet", "p", "--fail-on-incomplet");
    }

    // MTR-165: a flag; the acceptances are taken from a run of the whole scope, not compared with a snapshot
    public void testUpdateBaseline() {
        assertTrue(parse("p", "--update-baseline").updateBaseline());
        final CommandOptions options = parse("--update-baseline", "--fail-on-incomplete", "--profile", "complexity",
                "--scope", "module:app", "--output", "m.json", "p");
        assertTrue(options.updateBaseline());
        assertTrue(options.failOnIncomplete());
        assertEquals("p", options.project());

        assertUsageError("--update-baseline", "p", "--update-baseline=true");
        // named last in the message, after --update-baseline
        assertUsageError("--baseline.", "p", "--update-baseline", "--baseline", "a.met");
        assertUsageError("--changed-since", "--changed-since=origin/main", "p", "--update-baseline");
    }

    // MTR-185: a flag that goes with --update-baseline, over the whole project: a module, a directory or the changed
    // files do not measure elements that still exist. --scope project is the whole project
    public void testPruneBaseline() {
        assertTrue(parse("p", "--update-baseline", "--prune-baseline").pruneBaseline());
        assertTrue(parse("--prune-baseline", "p", "--scope", "project", "--update-baseline").pruneBaseline());
        assertFalse(parse("p", "--update-baseline").pruneBaseline());

        assertUsageError("--prune-baseline", "p", "--update-baseline", "--prune-baseline=true");
        assertUsageError("it needs --update-baseline", "p", "--prune-baseline");
        assertUsageError("it needs --update-baseline", "p", "--prune-baseline", "--changed-since", "main");
        assertUsageError("--scope module:app", "p", "--update-baseline", "--prune-baseline", "--scope", "module:app");
        assertUsageError("--scope directory:src", "p", "--prune-baseline", "--update-baseline",
                "--scope=directory:src");
        assertUsageError("--changed-since", "p", "--update-baseline", "--prune-baseline", "--changed-since", "main");
    }

    public void testScopes() {
        assertEquals(CommandOptions.Scope.PROJECT, parse("p", "--scope", "project").scope());
        assertEquals(new CommandOptions.Scope(CommandOptions.Scope.Kind.DIRECTORY, "src/main/java"),
                parse("p", "--scope", "directory:src/main/java").scope());
        // only the first colon separates: a Windows path keeps its drive
        assertEquals(new CommandOptions.Scope(CommandOptions.Scope.Kind.DIRECTORY, "C:\\work\\src"),
                parse("p", "--scope", "directory:C:\\work\\src").scope());
        assertUsageError("package:a", "p", "--scope", "package:a");
        assertUsageError("module:", "p", "--scope", "module:");
        assertUsageError("everything", "p", "--scope", "everything");
    }

    // MTR-163: the scope as the Markdown summary names it, in the words of the command line
    public void testTheArgumentOfAScope() {
        assertEquals("project", parse("p").scope().argument());
        assertEquals("module:core", parse("p", "--scope", "module:core").scope().argument());
        assertEquals("directory:app/src", parse("p", "--scope=directory:app/src").scope().argument());
    }

    public void testTheFormatOfAnOutput() {
        assertEquals(OutputFormat.HTML, parse("p", "--output", "report.HTM").outputs().get(0).format());
        assertEquals(OutputFormat.XML,
                parse("p", "--output", "metrics.txt", "--format", "XML").outputs().get(0).format());
        assertEquals(OutputFormat.SNAPSHOT,
                parse("p", "--format=snapshot", "--output", "latest").outputs().get(0).format());
        assertUsageError("metrics.txt", "p", "--output", "metrics.txt");
        // MTR-163: the JSON export, the SonarQube issues by the longer extension, and the Markdown summary
        assertEquals(List.of(new CommandOptions.Output("m.json", OutputFormat.JSON),
                        new CommandOptions.Output("m.sonar.json", OutputFormat.SONAR),
                        new CommandOptions.Output("summary.md", OutputFormat.MARKDOWN)),
                parse("p", "--output", "m.json", "--output", "m.sonar.json", "--output", "summary.md").outputs());
        assertEquals(OutputFormat.MARKDOWN,
                parse("p", "--output", "summary.txt", "--format", "markdown").outputs().get(0).format());
        assertEquals(OutputFormat.JSON,
                parse("p", "--output", "m.sonar.json", "--format", "json").outputs().get(0).format());
        // MTR-197: the GitLab report by its extension, or by --format for the name of the examples of GitLab
        assertEquals(List.of(new CommandOptions.Output("m.json", OutputFormat.JSON),
                        new CommandOptions.Output("m.sonar.json", OutputFormat.SONAR),
                        new CommandOptions.Output("m.codequality.json", OutputFormat.CODE_QUALITY)),
                parse("p", "--output", "m.json", "--output", "m.sonar.json", "--output", "m.codequality.json")
                        .outputs());
        assertEquals(OutputFormat.CODE_QUALITY, parse("p", "--output", "gl-code-quality-report.json",
                "--format", "codequality").outputs().get(0).format());
        assertUsageError("pdf", "p", "--output", "m.csv", "--format", "pdf");
        assertUsageError("--format", "p", "--output", "a.csv", "--output", "b.xml", "--format", "csv");
        assertUsageError("--format", "p", "--format", "csv");
    }

    public void testHelpWinsOverEverythingElse() {
        assertTrue(parse("--help").help());
        assertTrue(parse("p", "--no-such-option", "-h").help());
    }

    public void testUsageErrors() {
        assertUsageError("", new String[0]);
        assertUsageError("--fail-on-warning", "p", "--fail-on-warning");
        assertUsageError("-x", "p", "-x");
        assertUsageError("other", "p", "other");
        assertUsageError("--profile", "p", "--profile");
        assertUsageError("--profile", "p", "--profile=");
        // a value is never taken from the next option
        assertUsageError("--profile", "p", "--profile", "--fail-on-warnings");
        assertUsageError("--profile", "p", "--profile", "a", "--profile", "b");
        assertUsageError("--baseline", "p", "--baseline", "a.met", "--baseline=b.met");
        assertUsageError("--fail-on-warnings", "p", "--fail-on-warnings=true");
    }

    // stau-metro "$UNSET" would measure the current directory
    public void testABlankProjectIsAMissingOne() {
        final String missing = MetroBundle.message("cli.error.no-project");
        assertUsageError(missing);
        assertUsageError(missing, "");
        assertUsageError(missing, " ", "--update-baseline");
        assertEquals(".", parse(".").project());
    }

    public void testOutputsKeepTheirOrderAndRepeat() {
        final CommandOptions options = parse("p", "--output", "b.xml", "--output", "a.csv", "--output", "b.xml");

        assertEquals(List.of("b.xml", "a.csv", "b.xml"),
                options.outputs().stream().map(CommandOptions.Output::file).toList());
    }
}
