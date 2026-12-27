package stau.metro.ci;

import com.intellij.openapi.application.ApplicationInfo;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/// A job of continuous integration that runs the command of the plugin over the project, as a file of its service.
///
/// @param provider         the service
/// @param profile          the argument of `--profile`, or `null` for the default one of the command
/// @param changedFilesOnly whether a pull or merge request is judged only by the files that it changes
/// @param failOnWarnings   whether a value beyond a warning threshold makes the job fail too, and not only one beyond
///                         an error threshold
/// @param publishHotSpots  whether the hot spots go to the code scanning of GitHub or to the Code Quality of GitLab
/// @param ideVersion       the version of IntelliJ IDEA that the job downloads
/// @param pluginVersion    the version of the plugin that it downloads
/// @param directory        the directory of the project in its repository, with `/` between the names; empty for its root
/// @param buildTool        the build to import, `Gradle` or `Maven`, when the directory has both; else `null`
public record CiJob(@NotNull CiProvider provider, @Nullable String profile, boolean changedFilesOnly,
                    boolean failOnWarnings, boolean publishHotSpots, @NotNull @NonNls String ideVersion,
                    @NotNull @NonNls String pluginVersion, @NotNull @NonNls String directory,
                    @Nullable @NonNls String buildTool) {

    /// The version of IntelliJ IDEA that the jobs of the README download, which were tried with it.
    static final @NonNls String TRIED_IDE_VERSION = "2026.2.6";

    private static final @NonNls String INTELLIJ_IDEA = "IU";

    /// The version of IntelliJ IDEA for the job: the one that runs, so that both measure the same, or the one the jobs
    /// were tried with if the one that runs is a preview or another IDE, which cannot be downloaded in the same way.
    public static @NotNull @NonNls String versionOfTheIde() {
        final ApplicationInfo running = ApplicationInfo.getInstance();
        return INTELLIJ_IDEA.equals(running.getBuild().getProductCode()) && !running.isEAP()
                ? running.getFullVersion() : TRIED_IDE_VERSION;
    }

    /// What `--profile` has to say for the command to use the profile: nothing for its default one, the id of the
    /// other built-in ones, which no language changes, and the name of a project one.
    public static @Nullable String argumentFor(@NotNull MetricsProfile profile) {
        final String id = profile.getPrebuiltId();
        return id == null ? profile.getName() : PrebuiltMetricProfile.QUICK_HEALTH_CHECK.equals(id) ? null : id;
    }

    /// Whether the command finds a project profile with this name. It takes a name that ends in `.xml` as a file, the
    /// id of a built-in profile as that one, and what starts with `--` as another option.
    public static boolean canName(@NotNull String profileName) {
        return !profileName.toLowerCase(Locale.ROOT).endsWith(".xml") && !profileName.startsWith("--")
                && MetricsProfileRepository.getInstance().getPrebuiltProfile(profileName) == null;
    }

    /// The text of the file.
    ///
    /// @param joins the pipeline of the user that the job goes in, as [CiTarget#joins] says
    public @NotNull @NonNls String text(@Nullable GitLabPipeline joins) {
        final Set<String> options = new HashSet<>();
        if (profile != null) {
            options.add("profile");
        }
        if (changedFilesOnly) {
            options.add("changed");
        }
        if (failOnWarnings) {
            options.add("warnings");
        }
        if (publishHotSpots) {
            options.add("publish");
        }
        if (!directory.isEmpty()) {
            options.add("directory");
        }
        final String stage = joins == null ? null : joins.stage();
        if (stage != null) {
            options.add("stage");
        }
        final boolean branches = joins != null && joins.hasBranchPipelines();
        if (branches) {
            options.add("branches");
        }
        final String path = directory.isEmpty() ? "" : "/" + directory;
        final String suffix = suffixOf(directory);
        final String job = gitLabNameOf(directory);
        return CiTemplate.of(provider).fill(options, Map.ofEntries(
                Map.entry("IDE_VERSION", ideVersion),
                Map.entry("PLUGIN_VERSION", pluginVersion),
                Map.entry("PROFILE", profile == null ? "" : inShellQuotes(profile)),
                Map.entry("JVM_OPTIONS", buildTool == null ? "" : " -Dproject.open.type=" + buildTool),
                Map.entry("DIRECTORY", inShellQuotes(path)),
                Map.entry("DIRECTORY_IN_YAML", path.replace("\\", "\\\\").replace("\"", "\\\"")),
                Map.entry("SUFFIX", suffix),
                Map.entry("JOB", joins == null ? job : joins.freeNameFor(job)),
                Map.entry("OF_DIRECTORY", suffix.isEmpty() ? "" : " of " + suffix.substring(1)),
                Map.entry("STAGE", stage == null ? "" : stage),
                // Where a job of GitLab judges only the changed files, how the script knows it and since when
                Map.entry("REVIEW", branches ? "a branch other than the default one" : "a merge request"),
                Map.entry("IN_REVIEW", branches ? "[ \"$CI_COMMIT_BRANCH\" != \"$CI_DEFAULT_BRANCH\" ]"
                        : "[ -n \"$CI_MERGE_REQUEST_TARGET_BRANCH_NAME\" ]"),
                Map.entry("TARGET_BRANCH", branches ? "$CI_DEFAULT_BRANCH"
                        : "$CI_MERGE_REQUEST_TARGET_BRANCH_NAME")));
    }

    /// The name of the job of a project in GitLab, where all those of a pipeline need different ones.
    static @NotNull @NonNls String gitLabNameOf(@NotNull @NonNls String directory) {
        return "code_metrics" + suffixOf(directory);
    }

    /// What tells the job of a project in a directory of the repository from those of the others: a hyphen and the
    /// name of the directory, with the characters that any service takes in a name. Empty at the root.
    static @NotNull @NonNls String suffixOf(@NotNull @NonNls String directory) {
        return directory.isEmpty() ? "" : "-" + directory.replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    // For a text between double quotes in the script of a job, where the shell looks at these characters. GitHub looks
    // at the script before the shell does and replaces ${{ }} whatever is around it, so the text never has it whole
    private static String inShellQuotes(String text) {
        return text.replaceAll("[\\\\\"$`]", "\\\\$0").replace("\\${{", "\\$\"\"{{");
    }
}
