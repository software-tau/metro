package stau.metro.ui.charts;

import java.util.List;
import java.util.Map;

/// Finds parts of a lets-plot spec built as maps (the `*Spec` classes), for the tests of those specs.
@SuppressWarnings("unchecked")
final class SpecLookup {

    private SpecLookup() {
    }

    /// @return the scale of the aesthetic (`x`, `fill`...)
    static Map<String, Object> scale(Map<String, Object> spec, String aesthetic) {
        for (Object scale : (List<Object>) spec.get("scales")) {
            if (aesthetic.equals(((Map<String, Object>) scale).get("aesthetic"))) {
                return (Map<String, Object>) scale;
            }
        }
        throw new AssertionError("No scale " + aesthetic);
    }
}
