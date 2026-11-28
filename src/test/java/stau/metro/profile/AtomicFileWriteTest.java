package stau.metro.profile;

import junit.framework.TestCase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;

public class AtomicFileWriteTest extends TestCase {

    private static Path directoryWithOldProfile() throws IOException {
        final Path dir = Files.createTempDirectory("profiles");
        Files.writeString(dir.resolve("mine.xml"), "old");
        return dir;
    }

    private static List<Path> listing(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.toList();
        }
    }

    public void testInterruptedSaveKeepsThePreviousFile() throws IOException {
        final Path dir = directoryWithOldProfile();
        final Path target = dir.resolve("mine.xml");

        try {
            AtomicFileWrite.writeAtomically(target, temp -> {
                Files.writeString(temp, "<METRICS_PROFILE");
                throw new IOException("disk full");
            });
            fail("the failure of the writer was swallowed");
        } catch (IOException expected) {
            assertEquals("disk full", expected.getMessage());
        }

        assertEquals("old", Files.readString(target));
        assertEquals(List.of(target), listing(dir));
    }

    public void testSaveGoesThroughATemporaryFileBesideTheProfile() throws IOException {
        final Path dir = directoryWithOldProfile();
        final Path target = dir.resolve("mine.xml");

        AtomicFileWrite.writeAtomically(target, temp -> {
            assertEquals(dir, temp.getParent());
            assertTrue(temp.getFileName().toString().endsWith(".tmp"));
            Files.writeString(temp, "new");
        });

        assertEquals("new", Files.readString(target));
        assertEquals(List.of(target), listing(dir));
    }

    private static boolean isPosix(Path dir) {
        return dir.getFileSystem().supportedFileAttributeViews().contains("posix");
    }

    public void testSaveKeepsThePermissionsOfTheProfileItReplaces() throws IOException {
        final Path dir = directoryWithOldProfile();
        if (!isPosix(dir)) {
            return;
        }
        final Path target = dir.resolve("mine.xml");
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-rw-r--"));

        AtomicFileWrite.writeAtomically(target, temp -> Files.writeString(temp, "new"));

        assertEquals("new", Files.readString(target));
        assertEquals("rw-rw-r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(target)));
    }

    public void testSaveOverAReadOnlyProfileSucceedsAndKeepsItReadOnly() throws IOException {
        final Path dir = directoryWithOldProfile();
        if (!isPosix(dir)) {
            return;
        }
        final Path target = dir.resolve("mine.xml");
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("r--r--r--"));

        AtomicFileWrite.writeAtomically(target, temp -> Files.writeString(temp, "new"));

        assertEquals("new", Files.readString(target));
        assertEquals("r--r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(target)));
    }

    public void testANewProfileGetsTheDefaultPermissions() throws IOException {
        final Path dir = Files.createTempDirectory("profiles");
        if (!isPosix(dir)) {
            return;
        }
        // A plain file created by the JVM shows what the umask of this machine gives
        final Path reference = Files.createFile(dir.resolve("reference"));
        final Path target = dir.resolve("mine.xml");

        AtomicFileWrite.writeAtomically(target, temp -> Files.writeString(temp, "new"));

        assertEquals(PosixFilePermissions.toString(Files.getPosixFilePermissions(reference)),
                PosixFilePermissions.toString(Files.getPosixFilePermissions(target)));
    }
}
