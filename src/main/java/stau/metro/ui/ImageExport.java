package stau.metro.ui;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * A chart, or the map, that can be written to a file as it is shown, in the image formats of a report
 * ({@link ImageFiles}).
 */
public interface ImageExport {

    /**
     * The formats of the files, told apart by their extension.
     */
    enum Format {
        PNG("png"), SVG("svg");

        private final String extension;

        Format(String extension) {
            this.extension = extension;
        }

        public String extension() {
            return extension;
        }

        /**
         * @return the format whose extension the file name has, ignoring case; PNG for any other name
         */
        public static @NotNull Format of(@NotNull String fileName) {
            return fileName.toLowerCase(Locale.ROOT).endsWith('.' + SVG.extension) ? SVG : PNG;
        }

        /**
         * @return the file name with the extension of a format; with PNG's when it has none of them. The native save
         * panel of macOS adds the first extension of the filter, {@code .png}, to a name that ends in another, so
         * {@code cc.svg.png} is the {@code cc.svg} that was typed
         */
        public static @NotNull String withExtension(@NotNull String fileName) {
            final String typed = AddedExtension.strip(fileName, PNG.extension, Format::hasExtension);
            return hasExtension(typed) ? typed : typed + '.' + PNG.extension;
        }

        private static boolean hasExtension(@NotNull String fileName) {
            final String lower = fileName.toLowerCase(Locale.ROOT);
            return lower.endsWith('.' + PNG.extension) || lower.endsWith('.' + SVG.extension);
        }
    }

    /**
     * @return the chart as an SVG document
     * @throws IOException when the chart cannot be built
     */
    @NotNull String svg() throws IOException;

    /**
     * @return the chart as a PNG image
     * @throws IOException when the chart cannot be built
     */
    byte @NotNull [] png() throws IOException;

    /**
     * What is left to do to write a chart once the part that needs the EDT is done: it holds no Swing component, so it
     * can run in a background task.
     */
    @FunctionalInterface
    interface Ready {

        /**
         * Encodes the chart and writes it to the file.
         */
        void writeTo(@NotNull Path file) throws IOException;
    }

    /**
     * Does what the export needs the EDT for, and returns the rest of the work. A chart that is rendered without
     * Swing, as the lets-plot ones are, has nothing to do here: all of it is left to the {@link Ready}.
     *
     * @param format the format the file will have
     * @throws IOException when the chart cannot be built
     */
    default @NotNull Ready prepare(@NotNull Format format) throws IOException {
        return file -> Files.write(file, format == Format.SVG ? svg().getBytes(StandardCharsets.UTF_8) : png());
    }

    /**
     * Writes the chart in the format the extension of the file names; the SVG in UTF-8.
     */
    default void write(@NotNull Path file) throws IOException {
        prepare(Format.of(file.getFileName().toString())).writeTo(file);
    }
}
