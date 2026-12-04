package stau.metro.profile;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * Writes a file through a temporary file beside it, so that a failed write leaves the previous content in place.
 */
public final class AtomicFileWrite {

    private AtomicFileWrite() {
    }

    @FunctionalInterface
    public interface ContentWriter {
        void write(@NotNull Path file) throws IOException;
    }

    public static void writeAtomically(@NotNull Path requested, @NotNull ContentWriter writer) throws IOException {
        // A symbolic link is followed, so that the linked file gets the content and the link stays a link
        final Path target = Files.exists(requested) ? requested.toRealPath() : requested.toAbsolutePath();
        if (Files.isDirectory(target)) {
            // the move would replace an empty directory
            throw new FileSystemException(target.toString(), null, "Is a directory");
        }
        final Path dir = target.getParent();
        final boolean posix = dir.getFileSystem().supportedFileAttributeViews().contains("posix");
        final String prefix = target.getFileName() + ".";
        // rw-rw-rw- minus the umask, like any other file; createTempFile alone would make it rw-------
        final Path temp = posix
                ? Files.createTempFile(dir, prefix, ".tmp",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-rw-rw-")))
                : Files.createTempFile(dir, prefix, ".tmp");
        Throwable primary = null;
        try {
            writer.write(temp);
            // Before copying the permissions: a read-only target would make the temp file unwritable
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            if (posix && Files.exists(target)) {
                Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(target));
            }
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException | Error e) {
            primary = e;
            throw e;
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException e) {
                if (primary != null) {
                    primary.addSuppressed(e);
                }
            }
        }
    }

}
