package stau.metro.testutil;

import org.jetbrains.annotations.Nullable;
import org.junit.Assert;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Reads the raw message files, to check translations key by key.
 */
public final class BundleFiles {

    private BundleFiles() {
    }

    public static Properties properties(String bundleName, @Nullable String language) {
        final String resource = "/messages/" + bundleName + (language == null ? "" : "_" + language) + ".properties";
        try (InputStream in = BundleFiles.class.getResourceAsStream(resource)) {
            Assert.assertNotNull("Missing resource " + resource, in);
            final Properties properties = new Properties();
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return properties;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
