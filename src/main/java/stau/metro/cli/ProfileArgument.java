package stau.metro.cli;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/// The profile that the `--profile` argument of the headless command names. In this order:
///
/// 1. a profile file, when the argument ends in `.xml` or has a path separator: a file in the form of the stored user
///    profiles, read apart from the repository ([MetricsProfileRepository#readProfile]); a relative path is resolved
///    against the current directory;
/// 2. an included (prebuilt) profile by its id, such as `quick-health-check`;
/// 3. a project profile of the project measured, by its exact name ([ProjectProfiles]);
/// 4. an IDE profile, of the IDE configuration, by its exact name;
/// 5. an included profile by its name in English or in Spanish, in any case, such as `Complexity metrics`.
///
/// A project profile goes before an IDE profile of the same name: it is the one the team and the CI share, so the
/// command measures the same on every machine whatever profiles the IDE of each one has.
///
/// The project profiles are known only once the project is open, which takes long: [#beforeOpening] resolves what
/// does not depend on them, so that a wrong argument fails early, and [#resolve] the rest once the project is open.
final class ProfileArgument {

    private ProfileArgument() {
    }

    /// What the argument names before the project is opened: a profile file or an included profile by its id, which
    /// do not depend on the project; when the project has no project profiles, any profile. To be called in the EDT,
    /// where the profiles of the repository are read.
    ///
    /// @param withProjectProfiles whether the project may have project profiles (it has their file)
    /// @return the profile, or `null` if it depends on the project profiles: [#resolve] tells once the project is open
    /// @throws CommandException if the argument names no profile and the project has no project profiles, or the file
    ///                          cannot be read as one
    static @Nullable MetricsProfile beforeOpening(@NotNull String argument,
                                                  @NotNull MetricsProfileRepository repository,
                                                  boolean withProjectProfiles) {
        if (isPath(argument)) {
            return readFile(Path.of(argument).toAbsolutePath().normalize(), repository);
        }
        final MetricsProfile prebuilt = repository.getPrebuiltProfile(argument);
        if (prebuilt != null) {
            return prebuilt;
        }
        return withProjectProfiles ? null : resolve(argument, repository, null);
    }

    /// What the argument names, with the project profiles of the project open, if any. To be called in the EDT.
    ///
    /// @param projectProfiles the project profiles of the project measured, or `null` to look among the others only
    /// @throws CommandException if the argument names no profile, or the file cannot be read as one
    static @NotNull MetricsProfile resolve(@NotNull String argument, @NotNull MetricsProfileRepository repository,
                                           @Nullable ProjectProfiles projectProfiles) {
        if (isPath(argument)) {
            return readFile(Path.of(argument).toAbsolutePath().normalize(), repository);
        }
        final MetricsProfile prebuilt = repository.getPrebuiltProfile(argument);
        if (prebuilt != null) {
            return prebuilt;
        }
        final MetricsProfile project = projectProfiles == null ? null : projectProfiles.getProfile(argument);
        if (project != null) {
            return project;
        }
        final MetricsProfile ide = repository.getProfileByName(argument);
        if (ide != null) {
            return ide;
        }
        final MetricsProfile named = prebuiltNamed(argument, repository);
        if (named != null) {
            return named;
        }
        if (projectProfiles != null && projectProfiles.leftOutForItsName(argument)) {
            throw new CommandException(MetroBundle.message("cli.error.unknown-profile.invalid-name", argument,
                    ProjectProfiles.FILE_NAME));
        }
        final String ids = Arrays.stream(repository.getProfiles())
                .map(MetricsProfile::getPrebuiltId)
                .filter(Objects::nonNull)
                .collect(Collectors.joining(", "));
        final List<MetricsProfile> ofProject = projectProfiles == null ? List.of() : projectProfiles.getProfiles();
        if (ofProject.isEmpty()) {
            throw new CommandException(MetroBundle.message("cli.error.unknown-profile", argument, ids));
        }
        throw new CommandException(MetroBundle.message("cli.error.unknown-profile.with-project", argument, ids,
                ofProject.stream().map(MetricsProfile::getName).collect(Collectors.joining(", ")),
                ProjectProfiles.FILE_NAME));
    }

    /// Whether the argument is the path of a profile file, not a name.
    static boolean isPath(@NotNull String argument) {
        return argument.toLowerCase(Locale.ROOT).endsWith(".xml") || argument.indexOf('/') >= 0
                || argument.indexOf('\\') >= 0 || argument.indexOf(File.separatorChar) >= 0;
    }

    private static @NotNull MetricsProfile readFile(@NotNull Path file, @NotNull MetricsProfileRepository repository) {
        if (!Files.isRegularFile(file)) {
            throw new CommandException(MetroBundle.message("cli.error.profile-file-missing", file));
        }
        final MetricsProfile profile = repository.readProfile(file.toFile());
        if (profile == null) {
            throw new CommandException(MetroBundle.message("cli.error.profile-file-unreadable", file));
        }
        return profile;
    }

    private static @Nullable MetricsProfile prebuiltNamed(@NotNull String name,
                                                          @NotNull MetricsProfileRepository repository) {
        for (MetricsProfile profile : repository.getProfiles()) {
            final String id = profile.getPrebuiltId();
            if (id != null && (name.equalsIgnoreCase(PrebuiltMetricProfile.nameFor(id, Locale.ENGLISH))
                    || name.equalsIgnoreCase(PrebuiltMetricProfile.nameFor(id, StauLocale.SPANISH)))) {
                return profile;
            }
        }
        return null;
    }
}
