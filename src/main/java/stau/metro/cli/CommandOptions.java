package stau.metro.cli;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.MetroBundle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/// The arguments of the headless command, as [#parse] reads them from the command line (after the command name). Paths
/// are kept as they were written: the command resolves them.
///
/// @param project          the project directory
/// @param profile          what `--profile` names: an included profile by id or name, a project or IDE profile, or a
///                         profile file
/// @param scope            what `--scope` names
/// @param changedSince     the branch, tag or commit of `--changed-since`: only the files changed since it, and those
///                         not committed, are measured, within the scope; `null` to measure the whole scope
/// @param outputs          the files to write, in the order given
/// @param baseline         the snapshot to compare with, or `null`
/// @param failOnWarnings   whether values beyond a warning threshold fail too
/// @param failOnIncomplete whether a run where a metric failed or is partial fails, with [ExitCode#INCOMPLETE]
/// @param updateBaseline   whether the values of the run beyond a threshold are accepted in
///                         `.idea/stau-metro-baseline.xml` instead of judged ([BaselineUpdate]); never with a
///                         `baseline` or a `changedSince`
/// @param pruneBaseline    whether, with `updateBaseline`, the acceptances of the elements that the run no longer finds
///                         are removed too ([BaselineUpdate]); only with `updateBaseline` and the whole project as
///                         the scope
/// @param timeoutMinutes   how long the command waits at most for the project to open, import and index, in minutes
/// @param linkBase         the address up to the commit that the file and line of the Markdown summary link to
///                         (`https://github.com/org/repo/blob/<sha>`), without a final `/`: what `--link-base` gives
///                         or, without it, what `GITHUB_SERVER_URL`, `GITHUB_REPOSITORY` and `GITHUB_SHA` make; `null`
///                         for plain text (`--link-base none`, or no option and no variables)
/// @param linkBaseGiven    whether `linkBase` is what `--link-base` says, not what the environment makes of it (or
///                         whether `--link-base none` was given)
/// @param help             whether the usage was asked for; the other values are then the defaults
public record CommandOptions(@NotNull String project, @NotNull String profile, @NotNull Scope scope,
                             @Nullable String changedSince, @NotNull List<Output> outputs, @Nullable String baseline,
                             boolean failOnWarnings, boolean failOnIncomplete, boolean updateBaseline,
                             boolean pruneBaseline, int timeoutMinutes, @Nullable String linkBase,
                             boolean linkBaseGiven, boolean help) {

    /// The id of the command, as registered in `plugin.xml` and given to the IDE launcher.
    public static final @NonNls String COMMAND = "stau-metro";
    /// The profile without `--profile`.
    public static final @NonNls String DEFAULT_PROFILE = PrebuiltMetricProfile.QUICK_HEALTH_CHECK;
    /// The time limit without `--timeout`: room for the import of a large build on a slow agent, short of the limits of
    /// the CI services, so that a stuck start still ends with a message.
    public static final int DEFAULT_TIMEOUT_MINUTES = 30;

    @NonNls
    private static final String PROFILE = "--profile";
    @NonNls
    private static final String SCOPE = "--scope";
    @NonNls
    private static final String CHANGED_SINCE = "--changed-since";
    @NonNls
    private static final String OUTPUT = "--output";
    @NonNls
    private static final String FORMAT = "--format";
    @NonNls
    private static final String BASELINE = "--baseline";
    @NonNls
    private static final String FAIL_ON_WARNINGS = "--fail-on-warnings";
    @NonNls
    private static final String FAIL_ON_INCOMPLETE = "--fail-on-incomplete";
    @NonNls
    private static final String UPDATE_BASELINE = "--update-baseline";
    @NonNls
    private static final String PRUNE_BASELINE = "--prune-baseline";
    @NonNls
    private static final String TIMEOUT = "--timeout";
    @NonNls
    private static final String LINK_BASE = "--link-base";
    @NonNls
    private static final String NO_LINKS = "none";
    // A web address with a host, in visible ASCII, with no query and no fragment: the path of a file goes after it
    private static final Pattern WEB_ADDRESS = Pattern.compile(
            "https?://[\\x21-\\x7E&&[^/?#]]+(?:/[\\x21-\\x7E&&[^?#]]*)?", Pattern.CASE_INSENSITIVE);

    public CommandOptions {
        outputs = List.copyOf(outputs);
    }

    /// A file to write and its format.
    public record Output(@NotNull String file, @NotNull OutputFormat format) {
    }

    /// What `--scope` names: the whole project, a module by name, or a directory.
    ///
    /// @param value the name of the module or the path of the directory; `null` for the project
    public record Scope(@NotNull Kind kind, @Nullable String value) {

        public static final Scope PROJECT = new Scope(Kind.PROJECT, null);

        /// @return the scope as the command line gives it: `project`, `module:<name>` or `directory:<path>`
        public @NotNull @NonNls String argument() {
            return value == null ? "project" : kind.name().toLowerCase(Locale.ROOT) + ':' + value;
        }

        public enum Kind {
            PROJECT, MODULE, DIRECTORY
        }

        /// @throws UsageException if the text is not `project`, `module:<name>` or `directory:<path>`
        static @NotNull Scope parse(@NotNull String text) {
            if (text.equals("project")) {
                return PROJECT;
            }
            final int colon = text.indexOf(':');
            if (colon > 0 && colon < text.length() - 1) {
                final String value = text.substring(colon + 1);
                switch (text.substring(0, colon)) {
                    case "module" -> {
                        return new Scope(Kind.MODULE, value);
                    }
                    case "directory" -> {
                        return new Scope(Kind.DIRECTORY, value);
                    }
                    default -> {
                        // not a scope
                    }
                }
            }
            throw new UsageException(MetroBundle.message("cli.error.bad-scope", text));
        }
    }

    /// Reads the arguments that follow the command name. An option takes its value as the next argument (unless that
    /// is another option) or after `=`; options and the project directory go in any order. `-h` or `--help` anywhere
    /// asks for the usage, and nothing else is checked. Without `--link-base`, the base of the links of the Markdown
    /// summary is what `GITHUB_SERVER_URL`, `GITHUB_REPOSITORY` and `GITHUB_SHA` make, when all three are set.
    ///
    /// @param environment the value of an environment variable, or `null`; the process gives `System::getenv`, and
    ///                    tests give their own, so that the result does not depend on the job they run in
    ///
    /// @throws UsageException if an option is unknown, lacks its value or is repeated, a value is not valid, the format
    ///                        of an output cannot be told, there is no project directory or more than one,
    ///                        `--link-base` is not `none` or a web address, `--update-baseline` comes with
    ///                        `--baseline` or `--changed-since`, or `--prune-baseline` comes without
    ///                        `--update-baseline` or with a scope other than the project
    public static @NotNull CommandOptions parse(@NotNull List<String> args,
                                                @NotNull UnaryOperator<String> environment) {
        if (args.contains("-h") || args.contains("--help")) {
            return new CommandOptions("", DEFAULT_PROFILE, Scope.PROJECT, null, List.of(), null, false, false,
                    false, false, DEFAULT_TIMEOUT_MINUTES, null, false, true);
        }
        String project = null;
        String profile = null;
        String scope = null;
        String changedSince = null;
        String format = null;
        String baseline = null;
        String timeout = null;
        String linkBase = null;
        boolean failOnWarnings = false;
        boolean failOnIncomplete = false;
        boolean updateBaseline = false;
        boolean pruneBaseline = false;
        final List<String> outputFiles = new ArrayList<>();
        for (int i = 0; i < args.size(); i++) {
            final String arg = args.get(i);
            if (!arg.startsWith("-")) {
                if (project != null) {
                    throw new UsageException(MetroBundle.message("cli.error.extra-argument", arg));
                }
                project = arg;
                continue;
            }
            final int equals = arg.indexOf('=');
            final String name = equals < 0 ? arg : arg.substring(0, equals);
            if (name.equals(FAIL_ON_WARNINGS) || name.equals(FAIL_ON_INCOMPLETE) || name.equals(UPDATE_BASELINE)
                    || name.equals(PRUNE_BASELINE)) {
                if (equals >= 0) {
                    throw new UsageException(MetroBundle.message("cli.error.no-value-taken", name));
                }
                switch (name) {
                    case FAIL_ON_WARNINGS -> failOnWarnings = true;
                    case FAIL_ON_INCOMPLETE -> failOnIncomplete = true;
                    case PRUNE_BASELINE -> pruneBaseline = true;
                    default -> updateBaseline = true;
                }
                continue;
            }
            if (!List.of(PROFILE, SCOPE, CHANGED_SINCE, OUTPUT, FORMAT, BASELINE, TIMEOUT,
                    LINK_BASE).contains(name)) {
                throw new UsageException(MetroBundle.message("cli.error.unknown-option", name));
            }
            final String value;
            if (equals >= 0) {
                value = arg.substring(equals + 1);
            } else if (i + 1 < args.size() && !args.get(i + 1).startsWith("--")) {
                value = args.get(++i);
            } else {
                value = "";
            }
            if (value.isEmpty()) {
                throw new UsageException(MetroBundle.message("cli.error.missing-value", name));
            }
            switch (name) {
                case PROFILE -> profile = once(name, profile, value);
                case SCOPE -> scope = once(name, scope, value);
                case CHANGED_SINCE -> changedSince = once(name, changedSince, value);
                case OUTPUT -> outputFiles.add(value);
                case FORMAT -> format = once(name, format, value);
                case BASELINE -> baseline = once(name, baseline, value);
                case TIMEOUT -> timeout = once(name, timeout, value);
                case LINK_BASE -> linkBase = once(name, linkBase, value);
                default -> throw new IllegalStateException(name);
            }
        }
        // Blank is what an unset variable of a script gives; as a path, it would be the current directory
        if (project == null || project.isBlank()) {
            throw new UsageException(MetroBundle.message("cli.error.no-project"));
        }
        // The acceptances are taken from the run, not compared with a snapshot; and a run of changed files has values
        // of packages, modules and the project that cover only those files, which a baseline would accept as theirs
        if (updateBaseline && baseline != null) {
            throw new UsageException(MetroBundle.message("cli.error.update-baseline.with-baseline", UPDATE_BASELINE,
                    BASELINE));
        }
        if (updateBaseline && changedSince != null) {
            throw new UsageException(MetroBundle.message("cli.error.update-baseline.with-changed-since",
                    UPDATE_BASELINE, CHANGED_SINCE));
        }
        final Scope parsedScope = scope == null ? Scope.PROJECT : Scope.parse(scope);
        // Only a run of the whole project tells an element that is gone from one it did not measure; --changed-since
        // needs --update-baseline, which already refuses it
        if (pruneBaseline && !updateBaseline) {
            throw new UsageException(MetroBundle.message("cli.error.prune-baseline.without-update", PRUNE_BASELINE,
                    UPDATE_BASELINE));
        }
        if (pruneBaseline && parsedScope.kind() != Scope.Kind.PROJECT) {
            throw new UsageException(MetroBundle.message("cli.error.prune-baseline.with-scope", PRUNE_BASELINE,
                    SCOPE + ' ' + parsedScope.argument()));
        }
        return new CommandOptions(project, profile == null ? DEFAULT_PROFILE : profile, parsedScope, changedSince,
                outputs(outputFiles, format), baseline, failOnWarnings, failOnIncomplete, updateBaseline, pruneBaseline,
                timeout == null ? DEFAULT_TIMEOUT_MINUTES : minutes(timeout),
                linkBase == null ? linkBaseOf(environment) : linkBase(linkBase), linkBase != null, false);
    }

    // What --link-base says: none, or a web address, without its final slashes
    private static @Nullable String linkBase(@NotNull String text) {
        if (text.equals(NO_LINKS)) {
            return null;
        }
        if (!WEB_ADDRESS.matcher(text).matches()) {
            throw new UsageException(MetroBundle.message("cli.error.bad-link-base", text, NO_LINKS));
        }
        return withoutFinalSlashes(text);
    }

    // Without --link-base: the commit of GitHub Actions, when its three variables are there and make an address
    private static @Nullable String linkBaseOf(@NotNull UnaryOperator<String> environment) {
        final String server = environment.apply("GITHUB_SERVER_URL");
        final String repository = environment.apply("GITHUB_REPOSITORY");
        final String sha = environment.apply("GITHUB_SHA");
        if (server == null || server.isBlank() || repository == null || repository.isBlank() || sha == null
                || sha.isBlank()) {
            return null;
        }
        final String base = withoutFinalSlashes(server.strip()) + '/' + repository.strip() + "/blob/" + sha.strip();
        return WEB_ADDRESS.matcher(base).matches() ? base : null;
    }

    private static @NotNull String withoutFinalSlashes(@NotNull String text) {
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '/') {
            end--;
        }
        return text.substring(0, end);
    }

    // A whole number of minutes, at least one
    private static int minutes(@NotNull String text) {
        try {
            final int minutes = Integer.parseInt(text);
            if (minutes > 0) {
                return minutes;
            }
        } catch (NumberFormatException e) {
            // not a number
        }
        throw new UsageException(MetroBundle.message("cli.error.bad-timeout", text));
    }

    // The value of an option that may be given once
    private static @NotNull String once(@NotNull String name, @Nullable String previous, @NotNull String value) {
        if (previous != null) {
            throw new UsageException(MetroBundle.message("cli.error.repeated-option", name));
        }
        return value;
    }

    // Each file with the format of its extension; --format names the format of a single output whose extension is
    // another one
    private static @NotNull List<Output> outputs(@NotNull List<String> files, @Nullable String formatName) {
        if (formatName != null) {
            final OutputFormat format = OutputFormat.named(formatName);
            if (format == null) {
                throw new UsageException(MetroBundle.message("cli.error.bad-format", formatName));
            }
            if (files.size() != 1) {
                throw new UsageException(MetroBundle.message("cli.error.format-needs-one-output"));
            }
            return List.of(new Output(files.get(0), format));
        }
        final List<Output> outputs = new ArrayList<>(files.size());
        for (String file : files) {
            final OutputFormat format = OutputFormat.forFileName(file);
            if (format == null) {
                throw new UsageException(MetroBundle.message("cli.error.unknown-extension", file));
            }
            outputs.add(new Output(file, format));
        }
        return outputs;
    }
}
