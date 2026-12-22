package stau.metro.testutil;

import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.DetectedSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Hot spots of v(G) (warning 10, error 20) for the tests of the nested Summary. {@link #nested()} gives them in the
 * order of HotSpotFinder: p.Util (a context row, it is no hot spot) with parse() and format(), p.Big with sign() and
 * verify(), and the top-level p.KKt.top().
 */
public final class HotSpotFixture {

    /** p.Big and p.Util, classes */
    public static final Map<String, MetricLevel> TYPES = Map.of("p.Big", MetricLevel.CLASS,
            "p.Util", MetricLevel.CLASS);

    private HotSpotFixture() {
    }

    /** A method hot spot of v(G): an error over 20 when the value is above 20, otherwise a warning over 10 */
    public static HotSpot method(String element, double value, Change change) {
        return hotSpot(MetricLevel.METHOD, element, value, change);
    }

    /** The same crossing for a class or an interface, without change */
    public static HotSpot type(MetricLevel level, String element, double value) {
        return hotSpot(level, element, value, Change.NONE);
    }

    /** The six hot spots, in the order of HotSpotFinder */
    public static List<HotSpot> nested() {
        return List.of(method("p.Util.parse()", 60, Change.NEW),
                type(MetricLevel.CLASS, "p.Big", 40),
                method("p.Big.sign()", 30, Change.NONE),
                method("p.Big.verify()", 12, Change.NONE),
                method("p.KKt.top()", 12, Change.WORSE),
                method("p.Util.format()", 11, Change.NONE));
    }

    /** The six hot spots with design smells: p.Big is a God Class, and parse(), sign() and p.KKt.top() have others */
    public static List<HotSpot> smelly() {
        return nested().stream().map(hotSpot -> switch (hotSpot.element()) {
            case "p.Big" -> smelling(hotSpot, DesignSmell.GOD_CLASS, 12, 61, 0.18);
            case "p.Big.sign()" -> smelling(hotSpot, DesignSmell.FEATURE_ENVY, 8, 0.1, 2);
            case "p.Util.parse()" -> smelling(smelling(hotSpot, DesignSmell.FEATURE_ENVY, 6, 0, 1),
                    DesignSmell.BRAIN_METHOD, 90, 60, 4, 11);
            case "p.KKt.top()" -> smelling(hotSpot, DesignSmell.DISPERSED_COUPLING, 9, 0.5, 2);
            default -> hotSpot;
        }).toList();
    }

    /** The hot spot with one more smell, whose rule the values meet in its order (its first alternative) */
    public static HotSpot smelling(HotSpot hotSpot, DesignSmell smell, double... values) {
        final List<DesignSmell.Condition> conditions = smell.alternatives().get(0);
        final List<DetectedSmell.Evidence> evidence = IntStream.range(0, values.length)
                .mapToObj(i -> new DetectedSmell.Evidence(conditions.get(i), values[i])).toList();
        final List<DetectedSmell> smells = new ArrayList<>(hotSpot.smells());
        smells.add(new DetectedSmell(smell, evidence));
        return new HotSpot(hotSpot.level(), hotSpot.element(), hotSpot.crossings(), hotSpot.change(),
                hotSpot.acceptances(), smells);
    }

    private static HotSpot hotSpot(MetricLevel level, String element, double value, Change change) {
        final boolean error = value > 20;
        final Limit limit = new Limit(Side.ABOVE, error ? ThresholdLevel.ERROR : ThresholdLevel.WARNING,
                error ? 20 : 10, Source.REFERENCE);
        final Crossing crossing = new Crossing(MethodMetrics.CYCLOMATIC_COMPLEXITY, value, limit,
                error ? Severity.ERROR : Severity.WARNING, Crossing.excess(value, limit));
        return new HotSpot(level, element, List.of(crossing), change);
    }
}
