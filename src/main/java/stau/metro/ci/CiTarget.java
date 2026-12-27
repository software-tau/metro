package stau.metro.ci;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/// Where the file of a job goes. One that is there already is only replaced if it is of this plugin and has nothing but
/// the job of this project, and then the dialog says so: whatever else the project does in continuous integration stays
/// as it is, and the job goes to a file of its own.
///
/// GitHub reads every file of its directory. GitLab only reads `.gitlab-ci.yml`, so when the project has one with other
/// jobs, also one that this plugin wrote for another project of the repository, the file of the job has to be named
/// there ([#include]).
///
/// @param path     from the root of the repository, with `/` between the names
/// @param existing the text that the file has now, `null` for a new one
/// @param joins    the `.gitlab-ci.yml` of the user, whose jobs go in the same pipeline; `null` if there is none
/// @param other    another file that runs the command over the same project already, `null` if none does
public record CiTarget(@NotNull @NonNls String path, @Nullable String existing, @Nullable GitLabPipeline joins,
                       @Nullable @NonNls String other) {

    // In every job that runs the command
    private static final @NonNls String COMMAND = "stau-metro ";
    // How the files that this plugin writes begin
    private static final @NonNls String OWN = "# Measures the code with Stau Metro.";
    private static final @NonNls String EXTENSION = ".yml";
    // What they have, besides the job, and what the job is called in GitHub
    private static final Set<@NonNls String> WORKFLOW = Set.of("name", "on", "jobs");
    private static final @NonNls String JOBS = "jobs";
    private static final @NonNls String WORKFLOW_JOB = "metrics";

    public static @NotNull CiTarget of(@NotNull CiProject project, @NotNull CiProvider provider) {
        return provider == CiProvider.GITHUB ? forGitHub(project) : forGitLab(project);
    }

    private static CiTarget forGitHub(CiProject project) {
        final String suffix = CiJob.suffixOf(project.directory());
        final String path = freeOrOwn(project.files(), CiProject.WORKFLOWS + "/metrics" + suffix,
                CiProject.WORKFLOWS + "/stau-metro" + suffix, CiTarget::isOwnWorkflow);
        return new CiTarget(path, project.files().get(path), null,
                otherThat(project, path, CiProject.WORKFLOWS + "/"));
    }

    private static CiTarget forGitLab(CiProject project) {
        final String main = project.files().get(CiProject.GITLAB_FILE);
        final Predicate<String> own = text -> isOwnPipeline(text, project.directory());
        if (main == null || own.test(main)) {
            return new CiTarget(CiProject.GITLAB_FILE, main, null, null);
        }
        final String name = CiProject.GITLAB_DIRECTORY + "/stau-metro" + CiJob.suffixOf(project.directory());
        final String path = freeOrOwn(project.files(), name, name, own);
        return new CiTarget(path, project.files().get(path), new GitLabPipeline(main),
                otherThat(project, path, CiProject.GITLAB_FILE));
    }

    // The first name whose file is not there, or is one that this plugin wrote and nobody added anything to
    private static String freeOrOwn(Map<String, String> files, String name, String alternative, Predicate<String> own) {
        String path = name + EXTENSION;
        for (int number = 1; files.containsKey(path) && !own.test(files.get(path)); number++) {
            path = alternative + (number == 1 ? "" : "-" + number) + EXTENSION;
        }
        return path;
    }

    private static boolean isOwnWorkflow(String text) {
        return text.startsWith(OWN) && WORKFLOW.containsAll(YamlOutline.topOf(text))
                && YamlOutline.under(text, JOBS).equals(List.of(WORKFLOW_JOB));
    }

    // Every job of GitLab is at the top of its file, and so are the settings of all of them
    private static boolean isOwnPipeline(String text, String directory) {
        final List<String> names = YamlOutline.topOf(text);
        return text.startsWith(OWN) && names.size() == 1
                && GitLabPipeline.isNameOf(CiJob.gitLabNameOf(directory), names.getFirst());
    }

    // Of a project in a directory, the jobs of the others in the same repository are no news
    private static @Nullable String otherThat(CiProject project, String path, String where) {
        return project.files().entrySet().stream()
                .filter(file -> file.getKey().startsWith(where) && !file.getKey().equals(path)
                        && file.getValue().contains(COMMAND)
                        && (project.directory().isEmpty() || file.getValue().contains(project.directory())))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /// The lines that the user still has to add to `.gitlab-ci.yml` so that GitLab reads the file, `null` if none.
    public @Nullable @NonNls String include() {
        return joins == null ? null : joins.includeOf(path);
    }

    /// Whether writing the text changes a file that is already there.
    public boolean replaces(@NotNull @NonNls String text) {
        return existing != null && !existing.equals(text);
    }
}
