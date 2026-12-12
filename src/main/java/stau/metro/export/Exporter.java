package stau.metro.export;

import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.AtomicFileWrite;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public interface Exporter {

    /**
     * Writes the export to the file through a temporary file (see {@link #exportToFile}).
     */
    default void export(String fileName) throws IOException {
        exportToFile(this, fileName);
    }

    void export(PrintWriter writer) throws IOException;

    /**
     * Writes the export to {@code out} in UTF-8; a failed write throws the {@link IOException} of the stream, not only
     * the incomplete export that {@link PrintWriter} reports.
     */
    static void export(@NotNull Exporter exporter, @NotNull OutputStream out) throws IOException {
        final FailureKeepingStream stream = new FailureKeepingStream(out);
        final PrintWriter writer = new PrintWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8));
        try {
            exporter.export(writer);
            writer.flush();
        } catch (IOException e) {
            throw stream.failure() != null ? stream.failure() : e;
        }
        if (stream.failure() != null) {
            throw stream.failure();
        }
    }

    /**
     * Writes the export to the file through a temporary file, so that a failed export leaves the previous file.
     */
    static void exportToFile(@NotNull Exporter exporter, @NotNull String fileName) throws IOException {
        AtomicFileWrite.writeAtomically(Path.of(fileName).toAbsolutePath(), temp -> {
            try (OutputStream out = Files.newOutputStream(temp)) {
                export(exporter, out);
            }
        });
    }

    /**
     * Writes a line that ends in {@code \n} on every system, not in the line separator of the system as
     * {@link PrintWriter#println} does, so that a report is the same bytes wherever it is made.
     */
    static void line(@NotNull PrintWriter writer, @NotNull CharSequence text) {
        writer.append(text).append('\n');
    }

    static void checkWritten(@NotNull PrintWriter writer) throws IOException {
        if (writer.checkError()) {
            throw new IOException(MetroBundle.message("export.incomplete"));
        }
    }
}
