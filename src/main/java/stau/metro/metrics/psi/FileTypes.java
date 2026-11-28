package stau.metro.metrics.psi;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;

/// The file types the metrics select files by, including a stand-in for a type that is not installed.
public final class FileTypes {

    // Matches no file, so a metric for a missing file type counts nothing instead of every file.
    private static final FileType NO_FILE_TYPE = new FileType() {
        @NotNull
        @Override
        public String getName() {
            return "stau.metro.NoFileType";
        }

        @NotNull
        @Override
        public String getDescription() {
            return "";
        }

        @NotNull
        @Override
        public String getDefaultExtension() {
            return "";
        }

        @Override
        public Icon getIcon() {
            return null;
        }

        @Override
        public boolean isBinary() {
            return false;
        }
    };

    private FileTypes() {
    }

    /**
     * Looks up a file type by its registered name rather than by class, because some file type classes move
     * between IDE versions (e.g. XmlFileType and HtmlFileType moved to the bundled "XML and HTML" plugin in 263).
     * Returns a file type matching no file if none is registered under that name (e.g. the plugin is disabled).
     */
    @NotNull
    public static FileType byName(@NotNull String name) {
        final FileType fileType = FileTypeManager.getInstance().findFileTypeByName(name);
        return fileType != null ? fileType : NO_FILE_TYPE;
    }
}
