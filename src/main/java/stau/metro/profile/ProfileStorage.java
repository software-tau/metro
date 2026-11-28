package stau.metro.profile;

import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The files of the user profiles: one {@code <name>.xml} per profile in the {@code stau-metro-profiles} directory of
 * the IDE configuration.
 */
final class ProfileStorage {

    private static final Logger LOG = Logger.getInstance(ProfileStorage.class);

    @NonNls
    private static final String DIRECTORY = PathManager.getConfigPath() + File.separator + "stau-metro-profiles";

    private ProfileStorage() {
    }

    static File fileFor(String profileName) {
        return fileFor(new File(DIRECTORY), profileName);
    }

    private static File fileFor(File directory, String profileName) {
        return new File(directory, profileName + ".xml");
    }

    static void save(MetricsProfile profile) throws IOException {
        save(new File(DIRECTORY), profile);
    }

    /**
     * Writes the profile to its own file and removes the one it was loaded from when that was another (a copy renamed
     * by hand), so that only one file holds it.
     */
    static void save(File directory, MetricsProfile profile) throws IOException {
        Files.createDirectories(directory.toPath());
        final File file = fileFor(directory, profile.getName());
        MetricsProfileXml.write(profile, file);
        final File source = profile.getStoredFile();
        // On a file system that ignores case, x.xml is X.xml: the file just written
        if (source != null && source.exists() && !Files.isSameFile(source.toPath(), file.toPath())) {
            Files.delete(source.toPath());
        }
        profile.setStoredFile(file);
    }

    /**
     * @return the profiles that can be read, ordered by name
     */
    static List<MetricsProfile> loadAll(MetricRepository metrics) {
        return loadAll(new File(DIRECTORY), metrics);
    }

    /**
     * A profile whose name is not valid is left out. Of the profiles whose names differ only in case (a copy of a
     * file, for instance), one is kept: the one in the file a save would write, else the one in the first file by
     * name.
     */
    static List<MetricsProfile> loadAll(File directory, MetricRepository metrics) {
        final File[] files = directory.listFiles((dir, name) -> name.endsWith(".xml"));
        final List<MetricsProfile> result = new ArrayList<>();
        if (files == null) {
            return result;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        final Map<String, MetricsProfile> byName = new LinkedHashMap<>();
        final Map<String, File> sources = new HashMap<>();
        for (File file : files) {
            final MetricsProfile profile = MetricsProfileXml.read(file, metrics);
            if (profile == null) {
                continue;
            }
            final String name = profile.getName();
            if (!ProfileNames.isValid(name)) {
                LOG.warn("Profile '" + name + "' in " + file + " not loaded: the name is not valid");
                continue;
            }
            final String key = name.toLowerCase(Locale.ROOT);
            final File kept = sources.get(key);
            if (kept == null || !isOwnFile(kept, byName.get(key)) && isOwnFile(file, profile)) {
                if (kept != null) {
                    LOG.warn("Profile '" + byName.get(key).getName() + "' in " + kept + " not loaded: " + file
                            + " has the same name");
                }
                byName.put(key, profile);
                sources.put(key, file);
                profile.setStoredFile(file);
            } else {
                LOG.warn("Profile '" + name + "' in " + file + " not loaded: " + kept + " has the same name");
            }
        }
        result.addAll(byName.values());
        result.sort(Comparator.comparing(MetricsProfile::getName));
        return result;
    }

    private static boolean isOwnFile(File file, MetricsProfile profile) {
        return file.getName().equals(profile.getName() + ".xml");
    }

    /**
     * @return the profile read again from the file it was loaded from (its own file when it has none), or null
     */
    static @Nullable MetricsProfile load(MetricsProfile profile, MetricRepository metrics) {
        final File source = profile.getStoredFile();
        final File file = source != null ? source : fileFor(profile.getName());
        final MetricsProfile loaded = MetricsProfileXml.read(file, metrics);
        if (loaded != null) {
            loaded.setStoredFile(file);
        }
        return loaded;
    }

    static void delete(MetricsProfile profile) throws IOException {
        delete(new File(DIRECTORY), profile);
    }

    /** Deletes the file the profile was loaded from and its own file, so that it does not come back on a restart */
    static void delete(File directory, MetricsProfile profile) throws IOException {
        final File source = profile.getStoredFile();
        if (source != null) {
            Files.deleteIfExists(source.toPath());
        }
        Files.deleteIfExists(fileFor(directory, profile.getName()).toPath());
    }
}
