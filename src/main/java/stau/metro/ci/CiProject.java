package stau.metro.ci;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.profile.ProjectProfiles;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.RepositoryProvider;
import stau.metro.sharing.SharedFilesCheck;
import stau.metro.sharing.SharedFilesCheck.Ignored;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/// What the jobs of a project depend on, as it is on the disk: where its repository is, which service it uses, the
/// files of continuous integration that it has and what Git ignores.
///
/// @param root      the directory where the services look for their files: the root of the repository, or the directory
///                  of the project if it is in none
/// @param directory the directory of the project from there, with `/` between the names; empty for the root itself
/// @param provider  the service that the repository seems to use, `null` if nothing tells
/// @param buildTool the build that the project comes from, `Gradle` or `Maven`, when its directory has both; else `null`
/// @param files     the text of the files of continuous integration by their path from the root, whatever their line
///                  separator, with `\n`
/// @param ignored   the files that the plugin shares in `.idea` and Git ignores, whether they exist or not
public record CiProject(@NotNull Path root, @NotNull @NonNls String directory, @Nullable CiProvider provider,
                        @Nullable @NonNls String buildTool, @NotNull Map<@NonNls String, String> files,
                        @NotNull List<Ignored> ignored) {

    static final @NonNls String WORKFLOWS = ".github/workflows";
    static final @NonNls String GITLAB_FILE = ".gitlab-ci.yml";
    static final @NonNls String GITLAB_DIRECTORY = ".gitlab";

    private static final Logger LOG = Logger.getInstance(CiProject.class);

    /// Reads it. Runs Git, so neither in the EDT nor in a read action.
    ///
    /// @return `null` if the project is in no directory of the disk
    public static @Nullable CiProject read(@NotNull Project project) {
        final Path projectDirectory = SharedFiles.directoryOf(project);
        if (projectDirectory == null) {
            return null;
        }
        final Path root = repositoryOf(projectDirectory);
        final Map<String, String> files = filesIn(root);
        return new CiProject(root, root.relativize(projectDirectory).toString().replace('\\', '/'),
                providerOf(remotesOf(project), root, files), buildToolOf(projectDirectory), files,
                SharedFilesCheck.getInstance(project).ignored(List.of(ProjectBaseline.FILE_NAME,
                        ProjectProfiles.FILE_NAME, ProjectRunSettings.FILE_NAME)));
    }

    private static Path repositoryOf(Path directory) {
        for (final RepositoryProvider provider : RepositoryProvider.EP_NAME.getExtensionList()) {
            final Path root = provider.repositoryOf(directory);
            if (root != null) {
                return root;
            }
        }
        return directory;
    }

    private static List<String> remotesOf(Project project) {
        final List<String> remotes = new ArrayList<>();
        RepositoryProvider.EP_NAME.getExtensionList().forEach(provider -> remotes.addAll(provider.remoteUrls(project)));
        return remotes;
    }

    /// The service that the first remote with a known one is in or, if none tells, as an own server with any name does
    /// not, that of the files that the repository has.
    static @Nullable CiProvider providerOf(@NotNull List<@NonNls String> remotes, @NotNull Path root,
                                           @NotNull Map<String, String> files) {
        for (final String remote : remotes) {
            final String host = hostOf(remote);
            if (host.contains("gitlab")) {
                return CiProvider.GITLAB;
            }
            if (host.contains("github")) {
                return CiProvider.GITHUB;
            }
        }
        if (files.containsKey(GITLAB_FILE)) {
            return CiProvider.GITLAB;
        }
        return Files.isDirectory(root.resolve(".github")) ? CiProvider.GITHUB
                : Files.isDirectory(root.resolve(GITLAB_DIRECTORY)) ? CiProvider.GITLAB : null;
    }

    /// The host of the address of a remote, in any of the forms that Git takes: `https://host/path`,
    /// `ssh://user@host:port/path` and `user@host:path`; empty for a path of the disk. Only the host tells the service,
    /// as the path may have the name of any.
    static @NotNull @NonNls String hostOf(@NotNull @NonNls String remote) {
        final int scheme = remote.indexOf("://");
        final String address = scheme < 0 ? remote : remote.substring(scheme + 3);
        final int slash = address.indexOf('/');
        final String server = slash < 0 ? address : address.substring(0, slash);
        if (scheme < 0 && server.indexOf(':') < 0) {
            return "";
        }
        // The password of the user may have any of these characters, and the host has none
        final String host = server.substring(server.lastIndexOf('@') + 1);
        final int port = host.indexOf(':');
        return (port < 0 ? host : host.substring(0, port)).toLowerCase(Locale.ROOT);
    }

    // The IDE keeps the link to a Gradle build in .idea/gradle.xml
    private static @Nullable String buildToolOf(Path directory) {
        final boolean gradle = Stream.of("build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts")
                .anyMatch(name -> Files.exists(directory.resolve(name)));
        if (!gradle || !Files.exists(directory.resolve("pom.xml"))) {
            return null;
        }
        return Files.exists(directory.resolve(Project.DIRECTORY_STORE_FOLDER).resolve("gradle.xml")) ? "Gradle"
                : "Maven";
    }

    private static Map<String, String> filesIn(Path root) {
        final Map<String, String> files = new TreeMap<>();
        read(root, root.resolve(GITLAB_FILE), files);
        for (final String directory : List.of(WORKFLOWS, GITLAB_DIRECTORY)) {
            final Path path = root.resolve(directory);
            if (Files.isDirectory(path)) {
                try (Stream<Path> entries = Files.list(path)) {
                    entries.filter(file -> file.toString().endsWith(".yml") || file.toString().endsWith(".yaml"))
                            .forEach(file -> read(root, file, files));
                } catch (IOException e) {
                    LOG.info("Cannot list " + path, e);
                }
            }
        }
        return files;
    }

    // A file that is there and cannot be read counts as one with nothing that the plugin knows, not as a missing one
    private static void read(Path root, Path file, Map<String, String> files) {
        if (Files.isRegularFile(file)) {
            String text = "";
            try {
                text = StringUtil.convertLineSeparators(Files.readString(file));
            } catch (IOException e) {
                LOG.info("Cannot read " + file, e);
            }
            files.put(root.relativize(file).toString().replace('\\', '/'), text);
        }
    }
}
