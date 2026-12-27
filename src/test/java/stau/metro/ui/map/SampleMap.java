package stau.metro.ui.map;

import stau.metro.core.MetricLevel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A map of three methods for the tests: one beyond the error threshold and one inside, both of the file A.java of the
/// package p, and one without a value in the package q.
final class SampleMap {

    static final MapElement BIG = method("p.A.big()");
    static final MapElement OK = method("p.A.ok()");
    static final MapElement NONE = method("q.B.none()");

    private SampleMap() {
    }

    static MapElement method(String name) {
        return new MapElement(MetricLevel.METHOD, name);
    }

    static Map<MapElement, CodeSpan> spans() {
        return Map.of(BIG, new CodeSpan("p", "/src/p/A.java", 0, 100, 12),
                OK, new CodeSpan("p", "/src/p/A.java", 200, 300, 6),
                NONE, new CodeSpan("q", "/src/q/B.java", 0, 100, 6));
    }

    static MapGroup tree() {
        return MapGroup.of(List.of(BIG, OK, NONE), spans(), true);
    }

    static MapLegend legend() {
        return new MapLegend(null, List.of(new MapLegend.Entry(MapFill.INSIDE, "OK", null),
                new MapLegend.Entry(MapFill.WARNING, "Warning > 10", null),
                new MapLegend.Entry(MapFill.ERROR, "Error > 20", null)));
    }

    /// The colors of the zones of a threshold of 20
    static MapColoring zones() {
        return zones(null);
    }

    static MapColoring zones(String note) {
        final Map<MapElement, String> values = Map.of(BIG, "23", OK, "4");
        return new MapColoring("Cyclomatic complexity", "Methods", true,
                Map.of(BIG, MapFill.ERROR, OK, MapFill.INSIDE, NONE, MapFill.NO_VALUE), legend(), values::get,
                element -> List.of("v(G): " + values.getOrDefault(element, "no value")), note);
    }

    /// The colors of a metric without thresholds
    static MapColoring scale() {
        final Map<MapElement, Double> values = new HashMap<>();
        values.put(BIG, 23.0);
        values.put(OK, 4.0);
        values.put(NONE, null);
        final MapScale scale = MapScale.of(values, value -> Integer.toString((int) value));
        return new MapColoring("Statements", "Methods", true, scale.fills(), new MapLegend(scale.legend(), List.of()),
                element -> null, element -> List.of(), null);
    }
}
