package stau.metro.ui;

import com.intellij.openapi.util.io.NioFiles;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class ExportedFilesTest extends BasePlatformTestCase {

    // MTR-156: a file written with java.nio is not in the VFS of a directory the IDE already listed
    public void testANewFileIsFoundByTheVfs() throws IOException {
        final Path directory = Files.createTempDirectory("exported-files");
        try {
            final VirtualFile parent = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
            assertNotNull(parent);
            assertEquals(0, parent.getChildren().length);
            final Path file = directory.resolve("report.csv");
            Files.writeString(file, "a");

            ExportedFiles.refresh(file);

            PlatformTestUtil.waitWithEventsDispatching("The new file is not in the VFS",
                    () -> LocalFileSystem.getInstance().findFileByNioFile(file) != null, 20);
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }

    // MTR-156: exporting twice to the same file shows the second export, not the first one that the VFS cached
    public void testAReplacedFileIsReloaded() throws IOException {
        final Path directory = Files.createTempDirectory("exported-files");
        try {
            final Path file = directory.resolve("report.csv");
            Files.writeString(file, "first");
            ExportedFiles.refresh(file);
            final VirtualFile virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file);
            assertNotNull(virtualFile);
            assertEquals("first", VfsUtilCore.loadText(virtualFile));

            Files.writeString(file, "the second export");
            ExportedFiles.refresh(file);

            PlatformTestUtil.waitWithEventsDispatching("The replaced file was not reloaded", () -> {
                try {
                    return "the second export".equals(VfsUtilCore.loadText(virtualFile));
                } catch (IOException e) {
                    return false;
                }
            }, 20);
        } finally {
            NioFiles.deleteRecursively(directory);
        }
    }
}
