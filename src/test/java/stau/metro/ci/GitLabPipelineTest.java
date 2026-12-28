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

    public void testTheCommentsAndTheEmptyLinesOfTheStages() {
        assertEquals("verify", stage("stages: # in order\n  - build\n  - verify\n"));
        assertEquals("verify", stage("stages:\n\n  # first\n\n  - build\n \n  - verify\n"));
        assertNull(stage("stages:   # in order\n\n  - build\n\n  - test\n"));
        assertEquals("verify", stage("stages: [ # in order, all\n  build, # first\n\n  verify ] # last\n"));
        assertNull(stage("stages: # none yet\n\nbuild:\n  script: make\n"));
    }

    public void testTheNamesOfTheStagesAsTheyAreWritten() {
        assertEquals("\"lint # 1, all\"", stage("stages:\n  - build\n  - \"lint # 1, all\" # both\n"));
        assertEquals("'lint, all'", stage("stages: [build, 'lint, all']\n"));
        assertEquals("lint, all", stage("stages:\n  - build\n  - lint, all\n"));
        assertEquals("lint#1", stage("stages: [build, lint#1]\n"));
        assertNull(stage("stages: ['build', 'test']\n"));
    }

    // The names of another list are not here to be read
    public void testStagesThatCannotBeRead() {
        assertNull(stage("stages: *all\n"));
        assertNull(stage("stages: !reference [.all, stages]\n"));
        assertNull(stage("stages:\n  - !reference [.all, stages]\n"));
        assertEquals("build", stage("stages:\n  - !reference [.all, stages]\n  - build\n"));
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
        // at the column of the others, or it would not be one of them
        assertEquals("- local: /.gitlab/stau-metro.yml\n",
                new GitLabPipeline("include:\n- local: /a.yml\n").includeOf(path));
        assertEquals("    - local: /.gitlab/stau-metro.yml\n",
                new GitLabPipeline("include: # all\n\n    - local: /a.yml\n").includeOf(path));
        assertEquals("  - local: /.gitlab/stau-metro.yml\n",
                new GitLabPipeline("include: jobs.yml\n").includeOf(path));
    }
}
