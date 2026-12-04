package stau.metro.run;

import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/// The version of the plugin that is running, written into the files it produces (snapshots and HTML reports). It is
/// read from a resource the build generates, so that it is the same in the tests and in the IDE.
public final class PluginVersion {

    private static final Logger LOG = Logger.getInstance(PluginVersion.class);
    @NonNls
    private static final String VERSION_RESOURCE = "/stau/metro/plugin-version.properties";
    @NonNls
    private static final String UNKNOWN = "unknown";

    private PluginVersion() {
    }

    /// @return the version, or `unknown` when the resource is missing or cannot be read
    public static @NotNull String get() {
        try (InputStream in = PluginVersion.class.getResourceAsStream(VERSION_RESOURCE)) {
            if (in != null) {
                final Properties properties = new Properties();
                properties.load(in);
                return properties.getProperty("version", UNKNOWN);
            }
        } catch (IOException e) {
            LOG.warn("Cannot read the plugin version", e);
        }
        return UNKNOWN;
    }
}
