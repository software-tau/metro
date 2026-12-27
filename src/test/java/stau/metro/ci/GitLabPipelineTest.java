package stau.metro.ci;

import junit.framework.TestCase;

public class GitLabPipelineTest extends TestCase {

    // GitLab rejects a file with a job in a stage that it does not have
    public void testTheStageOfTheJobIsOneOfThePipeline() {
        assertNull(stage("build:\n  script: make\n"));
        assertNull(stage("stages: [build, test]\n"));
        assertNull(stage("stages:\n  - build\n  - \"test\"  # the tests\n"));
        assertNull(stage("stages:\n# none yet\nbuild:\n  script: make\n"));
        assertNull(stage("# stages: [build]\nbuild:\n  script: make\n"));
        assertEquals("build", stage("stages: [build, deploy]\n"));
        assertEquals("verify", stage("image: x\nstages:\n  - build\n  # then\n  - verify # all\n  - deploy\n\njob:\n"));
        assertEquals("unit-tests", stage("stages:\n- build\n- unit-tests\n- deploy\nbuild:\n  stage: build\n"));
        assertEquals("'code quality'", stage("stages: [ build,\n  'code quality' ]\n"));
    }

    private static String stage(String text) {
        return new GitLabPipeline(text).stage();
    }

    public void testWithoutRulesTheOtherJobsRunInThePipelinesOfTheBranches() {
        assertTrue(new GitLabPipeline("build:\n  script: make rules\n").hasBranchPipelines());
        assertFalse(new GitLabPipeline("build:\n  rules:\n    - if: $CI_COMMIT_TAG\n").hasBranchPipelines());
        assertFalse(new GitLabPipeline("workflow:\n  rules:\n    - when: always\n").hasBranchPipelines());
        assertFalse(new GitLabPipeline("build:\n  only: [merge_requests]\n").hasBranchPipelines());
        // what it includes may have them
        assertFalse(new GitLabPipeline("include: jobs.yml\nbuild:\n  script: make\n").hasBranchPipelines());
    }

    public void testASecondIncludeWouldReplaceTheFirst() {
        final String path = ".gitlab/stau-metro.yml";

        assertEquals("include:\n  - local: /.gitlab/stau-metro.yml\n", new GitLabPipeline("a:\n").includeOf(path));
        assertEquals("  - local: /.gitlab/stau-metro.yml\n",
                new GitLabPipeline("include:\n  - local: /a.yml\n").includeOf(path));
        assertNull(new GitLabPipeline("include:\n  - local: .gitlab/stau-metro.yml\n").includeOf(path));
    }
}
