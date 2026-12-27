package stau.metro.ci;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/// The `.gitlab-ci.yml` that the project already has, whose jobs share the pipeline with the one of the plugin. That job
/// goes to a file of its own, and this is what it has to know of the others for GitLab to accept it and to run it with
/// them. The text is read by its lines, without a YAML library: what it does not find counts as not there.
///
/// @param text the text of the file, with `\n` between its lines
public record GitLabPipeline(@NotNull @NonNls String text) {

    // The stage of a job that names none
    private static final @NonNls String DEFAULT_STAGE = "test";
    private static final Pattern STAGES = Pattern.compile("^stages\\s*:[ \\t]*(\\[[^]]*]|(?:\\n[ \\t]*(?:-|#).*)+)",
            Pattern.MULTILINE);
    private static final Pattern MEASURING_STAGE = Pattern.compile("test|check|verif|quality|lint|analy",
            Pattern.CASE_INSENSITIVE);
    // What decides in which pipelines a job is; without any of them it is in those of the branches
    private static final Pattern RULES = Pattern.compile("^[ \\t]*(?:rules|workflow|only|except|include)\\s*:",
            Pattern.MULTILINE);
    private static final Pattern INCLUDE = Pattern.compile("^include\\s*:", Pattern.MULTILINE);

    /// The stage that the job has to name, as GitLab rejects the whole file if a job is in a stage that is not there.
    ///
    /// @return `null` if the one of a job that names none is there
    @Nullable @NonNls String stage() {
        final Matcher matcher = STAGES.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        final List<String> stages = Stream.of(matcher.group(1).split("[\\[\\],\\n]"))
                .map(item -> item.replaceFirst("\\s*#.*", "").replaceFirst("^\\s*-?\\s*", "").trim())
                .filter(item -> !item.isEmpty()).toList();
        if (stages.isEmpty() || stages.stream().map(GitLabPipeline::withoutQuotes).anyMatch(DEFAULT_STAGE::equals)) {
            return null;
        }
        return stages.stream().filter(stage -> MEASURING_STAGE.matcher(stage).find()).findFirst()
                .orElse(stages.getFirst());
    }

    /// The name for a job of the plugin among those of this file. GitLab takes two with the same one for the same job,
    /// and the file that includes the other decides what it does: the new one would change nothing.
    ///
    /// @param job the one it has when it is alone
    /// @return that one or, if it is taken, the same with a number that no directory gives ([CiJob#suffixOf])
    @NotNull @NonNls String freeNameFor(@NotNull @NonNls String job) {
        final List<String> taken = YamlOutline.topOf(text).stream().map(GitLabPipeline::withoutQuotes).toList();
        String name = job;
        for (int number = 2; taken.contains(name); number++) {
            name = job + "_" + number;
        }
        return name;
    }

    /// Whether a name is the one that a job has, alone or among others ([#freeNameFor]).
    static boolean isNameOf(@NotNull @NonNls String job, @NotNull @NonNls String name) {
        return name.startsWith(job) && name.substring(job.length()).matches("(?:_\\d+)?");
    }

    private static String withoutQuotes(String item) {
        return item.replaceAll("^[\"']|[\"']$", "");
    }

    /// Whether the other jobs run in the pipelines of the branches. With one of a merge request GitLab would start two
    /// pipelines, and it would look at the one without the other jobs to decide whether the request can be merged. A
    /// file that includes others does not tell.
    boolean hasBranchPipelines() {
        return !RULES.matcher(text).find();
    }

    /// Whether the file includes others already, so that one more goes in that list: a second `include` would replace
    /// the first one.
    public boolean hasInclude() {
        return INCLUDE.matcher(text).find();
    }

    /// The lines that the user has to add so that GitLab reads another file.
    ///
    /// @param path from the root of the repository
    /// @return `null` if the file names it already
    public @Nullable @NonNls String includeOf(@NotNull @NonNls String path) {
        final String item = "  - local: /" + path + "\n";
        return text.contains(path) ? null : hasInclude() ? item : "include:\n" + item;
    }
}
