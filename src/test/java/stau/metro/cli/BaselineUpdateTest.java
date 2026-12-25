package stau.metro.cli;

import com.intellij.openapi.util.io.FileUtil;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.testutil.PlainTestCase;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

/// MTR-165: the checks of `--update-baseline` around the file of the acceptances.
public class BaselineUpdateTest extends PlainTestCase {

    // The file is compared as it is written: -0.0 is written as 0, and reads back as 0.0
    public void testTheFileIsComparedAsItIsWritten() {
        final Acceptances negativeZero = Acceptances.of(List.of(new Acceptance("method.cc", "p.A.m()", -0.0, null)));
        final Acceptances zero = Acceptances.of(List.of(new Acceptance("method.cc", "p.A.m()", 0.0, null)));
        assertFalse(negativeZero.equals(zero));

        assertTrue(BaselineUpdate.sameInTheFile(negativeZero, zero));
        assertTrue(BaselineUpdate.sameInTheFile(Acceptances.NONE, Acceptances.NONE));
        assertFalse(BaselineUpdate.sameInTheFile(zero, Acceptances.of(List.of(
                new Acceptance("method.cc", "p.A.m()", 1.0, null)))));
        assertFalse(BaselineUpdate.sameInTheFile(zero, Acceptances.NONE));
        assertFalse(BaselineUpdate.sameInTheFile(zero, null));
    }

    // A project stored in a file keeps its acceptances in the .ipr file, which must be writable too
    public void testTheProjectFileOfAProjectStoredInAFile() throws IOException {
        final Path directory = FileUtil.createTempDirectory("stau-metro-ipr", null, true).toPath();
        BaselineUpdate.checkWritable(directory);
        final Path projectFile = directory.resolve("legacy.ipr");
        Files.writeString(projectFile, "<project version=\"4\" />\n");
        BaselineUpdate.checkWritable(directory);
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        Files.setPosixFilePermissions(projectFile, PosixFilePermissions.fromString("r--r--r--"));
        if (Files.isWritable(projectFile)) {
            // run by a user that writes anyway, such as root
            return;
        }
        try {
            BaselineUpdate.checkWritable(directory);
            fail("A read-only .ipr file passed");
        } catch (CommandException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(projectFile.toString()));
        }
    }
}
