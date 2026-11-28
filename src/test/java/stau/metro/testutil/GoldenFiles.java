package stau.metro.testutil;

import com.intellij.testFramework.UsefulTestCase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertNotNull;

/**
 * Compares text with a file of src/test/resources/golden, or rewrites the file when -PregenerateGolden=true
 * (system property stau.golden.regenerate).
 */
public final class GoldenFiles {

    private static final Path SOURCE = Path.of(System.getProperty("stau.golden.source", "src/test/resources/golden"));

    private GoldenFiles() {
    }

    public static void check(String name, String actual) throws IOException {
        if (Boolean.getBoolean("stau.golden.regenerate")) {
            Files.createDirectories(SOURCE);
            Files.writeString(SOURCE.resolve(name), actual, StandardCharsets.UTF_8);
            return;
        }
        try (InputStream in = GoldenFiles.class.getResourceAsStream("/golden/" + name)) {
            assertNotNull("Missing golden file " + name, in);
            UsefulTestCase.assertSameLines(new String(in.readAllBytes(), StandardCharsets.UTF_8), actual);
        }
    }
}
