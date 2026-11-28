package stau.metro.plugin;

import junit.framework.TestCase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class LicenseFilesTest extends TestCase {

    public void testLicenseAndNoticeShipWithThePlugin() throws IOException {
        final String license = read("/META-INF/LICENSE");
        final String notice = read("/META-INF/NOTICE");

        assertNotNull("META-INF/LICENSE is missing", license);
        assertNotNull("META-INF/NOTICE is missing", notice);
        assertTrue(license.contains("Apache License"));
        assertTrue(license.contains("Version 2.0, January 2004"));
        assertTrue(notice.contains("Stau Metro"));
        assertTrue(notice.contains("Stau Metro contributors"));
    }

    private static String read(final String resource) throws IOException {
        try (final InputStream in = LicenseFilesTest.class.getResourceAsStream(resource)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
