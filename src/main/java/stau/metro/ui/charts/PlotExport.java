package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.ui.ImageExport;

import java.io.IOException;
import java.util.Map;

/// The chart of a lets-plot spec as an image: its plot as 900 × 600 points, and the PNG at twice that.
record PlotExport(@NotNull Map<String, Object> spec) implements ImageExport {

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
