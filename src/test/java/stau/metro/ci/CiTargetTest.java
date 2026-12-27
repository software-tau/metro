package stau.metro.ci;

import junit.framework.TestCase;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static stau.metro.ci.CiProvider.GITHUB;
import static stau.metro.ci.CiProvider.GITLAB;

/// Which file the job goes to, and that no file of the user is ever taken.
public class CiTargetTest extends TestCase {

    private static final String OWN = new CiJob(GITHUB, null, false, false, false, "2026.2.6", "0.2.0", "", null)
            .text(null);
    private static final String OWN_GITLAB =
            new CiJob(GITLAB, null, false, false, true, "2026.2.6", "0.2.0", "", null).text(null);
    private static final String FOREIGN = "name: Metrics\non: push\n";

    public void testGitHubReadsEveryFileOfItsDirectory() {
        final CiTarget target = of(GITHUB, "", Map.of(".github/workflows/ci.yml", FOREIGN));

        assertEquals(".github/workflows/metrics.yml", target.path());
        assertNull(target.existing());
        assertNull(target.include());
        assertNull(target.other());
        assertFalse(target.replaces(OWN));
    }

    public void testAWorkflowOfTheUserWithThatNameStays() {
        assertEquals(".github/workflows/stau-metro.yml",
                of(GITHUB, "", Map.of(".github/workflows/metrics.yml", FOREIGN)).path());
        assertEquals(".github/workflows/stau-metro-2.yml", of(GITHUB, "", Map.of(
                ".github/workflows/metrics.yml", FOREIGN, ".github/workflows/stau-metro.yml", "")).path());
    }

    public void testTheFileOfThePluginIsReplacedAndTheDialogCanTell() {
        final CiTarget target = of(GITHUB, "", Map.of(".github/workflows/metrics.yml", OWN));

        assertEquals(".github/workflows/metrics.yml", target.path());
        assertEquals(OWN, target.existing());
        assertFalse(target.replaces(OWN));
        assertTrue(target.replaces(OWN_GITLAB));
    }

    // As one copied from the README
    public void testAnotherFileThatAlreadyRunsTheCommandIsNamed() {
        final String copied = "name: Code metrics\njobs:\n  a:\n    run: idea.sh stau-metro \"$GITHUB_WORKSPACE\"\n";
        final CiTarget target = of(GITHUB, "", Map.of(".github/workflows/metrics.yml", copied));

        assertEquals(".github/workflows/stau-metro.yml", target.path());
        assertEquals(".github/workflows/metrics.yml", target.other());
        assertEquals(".gitlab-ci.yml", of(GITLAB, "", Map.of(".gitlab-ci.yml", copied)).other());
    }

    public void testGitLabReadsOneFile() {
        final CiTarget alone = of(GITLAB, "", Map.of(".github/workflows/metrics.yml", OWN));
        assertEquals(".gitlab-ci.yml", alone.path());
        assertNull(alone.joins());
        assertNull(alone.other());

        final CiTarget own = of(GITLAB, "", Map.of(".gitlab-ci.yml", OWN_GITLAB));
        assertEquals(".gitlab-ci.yml", own.path());
        assertEquals(OWN_GITLAB, own.existing());
        assertNull(own.include());
    }

    public void testTheJobIsIncludedInThePipelineThatIsThere() {
        final CiTarget target = of(GITLAB, "", Map.of(".gitlab-ci.yml", "build:\n  script: make\n"));

        assertEquals(".gitlab/stau-metro.yml", target.path());
        assertNull(target.existing());
        assertEquals("include:\n  - local: /.gitlab/stau-metro.yml\n", target.include());
        assertNull(target.other());

        final CiTarget again = of(GITLAB, "", Map.of(".gitlab/stau-metro.yml", OWN_GITLAB,
                ".gitlab-ci.yml", "include:\n  - local: /.gitlab/stau-metro.yml\nbuild:\n  script: make\n"));
        assertEquals(".gitlab/stau-metro.yml", again.path());
        assertEquals(OWN_GITLAB, again.existing());
        assertNull(again.include());
    }

    // Whatever the team added below the job, or to all of them, stays: the job goes to a file of its own, with a name
    // of its own, as GitLab takes two jobs with the same one for the same
    public void testAPipelineOfThePluginWithSomethingElseIsOfTheUser() {
        for (final String added : List.of("build:\n  script: make\n", "\"build\" : { script: make }\n",
                "default:\n  tags: [linux]\n", "include:\n  - local: /other.yml\n", "---\nbuild:\n  script: make\n")) {
            final CiTarget target = of(GITLAB, "", Map.of(".gitlab-ci.yml", OWN_GITLAB + "\n" + added));

            assertEquals(added, ".gitlab/stau-metro.yml", target.path());
            assertNull(target.existing());
            assertEquals(".gitlab-ci.yml", target.other());
            assertNotNull(target.include());
            final String job = new CiJob(GITLAB, null, false, false, true, "2026.2.6", "0.2.0", "", null)
                    .text(target.joins());
            assertTrue(job, job.contains("\ncode_metrics_2:\n"));

            final CiTarget again = of(GITLAB, "", Map.of(".gitlab-ci.yml", OWN_GITLAB + "\n" + added,
                    ".gitlab/stau-metro.yml", job));
            assertEquals(".gitlab/stau-metro.yml", again.path());
            assertEquals(job, again.existing());
        }
    }

    public void testThePipelineOfAnotherProjectOfTheRepositoryStays() {
        final String shop = new CiJob(GITLAB, null, false, false, false, "2026.2.6", "0.2.0", "shop", null).text(null);
        final CiTarget target = of(GITLAB, "api", Map.of(".gitlab-ci.yml", shop));

        assertEquals(".gitlab/stau-metro-api.yml", target.path());
        assertEquals("include:\n  - local: /.gitlab/stau-metro-api.yml\n", target.include());
        assertNull("the one of another project is no news", target.other());
        final String job =
                new CiJob(GITLAB, null, false, false, false, "2026.2.6", "0.2.0", "api", null).text(target.joins());
        assertTrue(job, job.contains("\ncode_metrics-api:\n"));
        assertEquals("and that of the whole repository", ".gitlab/stau-metro.yml",
                of(GITLAB, "", Map.of(".gitlab-ci.yml", shop)).path());
        assertEquals(".gitlab-ci.yml", of(GITLAB, "shop", Map.of(".gitlab-ci.yml", shop)).path());
    }

    public void testAWorkflowOfThePluginWithSomethingElseIsOfTheUser() {
        for (final String text : List.of(OWN + "  deploy:\n    runs-on: ubuntu-latest\n",
                OWN + "\nconcurrency: metrics\n",
                OWN.replace("jobs:\n", "jobs:\n  # first\n  deploy:\n    runs-on: ubuntu-latest\n"))) {
            final CiTarget target = of(GITHUB, "", Map.of(".github/workflows/metrics.yml", text));

            assertEquals(text, ".github/workflows/stau-metro.yml", target.path());
            assertNull(target.existing());
            assertEquals(".github/workflows/metrics.yml", target.other());
        }
    }

    // Whatever was chosen, and also after a change inside the job, which the dialog shows
    public void testEveryJobOfThePluginIsItsOwn() {
        for (int options = 0; options < 32; options++) {
            for (final CiProvider provider : CiProvider.values()) {
                final String text = new CiJob(provider, (options & 1) == 0 ? null : "Team", (options & 2) == 0,
                        (options & 4) == 0, (options & 16) == 0, "2026.2.6", "0.2.0",
                        (options & 8) == 0 ? "" : "shop", null).text(null).replace("60", "90");
                final String path = provider == GITLAB ? ".gitlab-ci.yml"
                        : ".github/workflows/metrics" + ((options & 8) == 0 ? "" : "-shop") + ".yml";
                final CiTarget target = of(provider, (options & 8) == 0 ? "" : "shop", Map.of(path, text));
                assertEquals(path, target.path());
                assertEquals(text, target.existing());
            }
        }
    }

    public void testEachProjectOfARepositoryHasItsFile() {
        final String shop = new CiJob(GITHUB, null, false, false, false, "2026.2.6", "0.2.0", "shop", null).text(null);
        final CiTarget target = of(GITHUB, "back end/api", Map.of(".github/workflows/metrics-shop.yml", shop));

        assertEquals(".github/workflows/metrics-back-end-api.yml", target.path());
        assertNull("the one of another project is no news", target.other());
        assertEquals(".gitlab/stau-metro-back-end-api.yml",
                of(GITLAB, "back end/api", Map.of(".gitlab-ci.yml", "build:\n")).path());
    }

    private static CiTarget of(CiProvider provider, String directory, Map<String, String> files) {
        return CiTarget.of(new CiProject(Path.of("/repository"), directory, null, null, files, List.of()), provider);
    }
}
