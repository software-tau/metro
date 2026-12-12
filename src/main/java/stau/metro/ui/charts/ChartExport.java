package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.ui.AddedExtension;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * A chart the dialog can write to a file as it is shown in its tab, in the image formats of a report.
 */
interface ChartExport {

    /**
     * The formats of the files, told apart by their extension.
     */
    enum Format {
        PNG("png"), SVG("svg");

        private final String extension;

        Format(String extension) {
            this.extension = extension;
        }

        String extension() {
            return extension;
        }

        /**
         * @return the format whose extension the file name has, ignoring case; PNG for any other name
         */
        static @NotNull Format of(@NotNull String fileName) {
            return fileName.toLowerCase(Locale.ROOT).endsWith('.' + SVG.extension) ? SVG : PNG;
        }

        /**
         * @return the file name with the extension of a format; with PNG's when it has none of them. The native save
         * panel of macOS adds the first extension of the filter, {@code .png}, to a name that ends in another, so
         * {@code cc.svg.png} is the {@code cc.svg} that was typed
         */
        static @NotNull String withExtension(@NotNull String fileName) {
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

    /**
     * @return the export of a lets-plot chart: its plot as 900 × 600 points, and the PNG at twice that
     */
    static @NotNull ChartExport plot(@NotNull Map<String, Object> spec) {
        return new PlotExport(spec);
    }

    /**
     * The chart of a lets-plot spec.
     */
    record PlotExport(@NotNull Map<String, Object> spec) implements ChartExport {

        private static final double WIDTH = 900;
        private static final double HEIGHT = 600;
        private static final int PNG_SCALE = 2;

        @Override
        public @NotNull String svg() throws IOException {
            return PlotRenderer.svg(spec, WIDTH, HEIGHT);
        }

        @Override
        public byte @NotNull [] png() throws IOException {
            return PlotRenderer.png(spec, WIDTH, HEIGHT, PNG_SCALE);
        }
    }
}
