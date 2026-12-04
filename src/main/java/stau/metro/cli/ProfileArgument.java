package stau.metro.cli;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/// The profile that the `--profile` argument of the headless command names. In this order:
///
/// 1. a profile file, when the argument ends in `.xml` or has a path separator: a file in the form of the stored user
///    profiles, read apart from the repository ([MetricsProfileRepository#readProfile]); a relative path is resolved
///    against the current directory;
/// 2. an included (prebuilt) profile by its id, such as `quick-health-check`;
/// 3. a user profile of the IDE configuration by its exact name;
/// 4. an included profile by its name in English or in Spanish, in any case, such as `Complexity metrics`.
final class ProfileArgument {

    private ProfileArgument() {
    }

    /// To be called in the EDT, where the profiles of the repository are read.
    ///
    /// @throws CommandException if the argument names no profile, or the file cannot be read as one
    static @NotNull MetricsProfile resolve(@NotNull String argument, @NotNull MetricsProfileRepository repository) {
        if (isPath(argument)) {
            return readFile(Path.of(argument).toAbsolutePath().normalize(), repository);
        }
        final MetricsProfile prebuilt = repository.getPrebuiltProfile(argument);
        if (prebuilt != null) {
            return prebuilt;
        }
        final MetricsProfile user = repository.getProfileByName(argument);
        if (user != null) {
            return user;
        }
        final MetricsProfile named = prebuiltNamed(argument, repository);
        if (named != null) {
            return named;
        }
        final String ids = Arrays.stream(repository.getProfiles())
                .map(MetricsProfile::getPrebuiltId)
                .filter(Objects::nonNull)
                .collect(Collectors.joining(", "));
        throw new CommandException(MetroBundle.message("cli.error.unknown-profile", argument, ids));
    }

    private static boolean isPath(@NotNull String argument) {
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
