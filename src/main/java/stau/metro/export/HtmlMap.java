package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.RowKeys;
import stau.metro.thresholds.Severity;
import stau.metro.treemap.Treemap;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/// The map of an HTML report, an SVG treemap: a rectangle for each class and interface inside that of its package, as
/// large as its lines of code and with the color of its worst severity or that of its methods, that links to its row.
///
/// The lines are those that the run measured: Source Lines of Code or, without them, Lines of Code. Neither counts the
/// nested classes, which have their own rectangle, so no line is in the map twice. Without values of either, or when
/// they may be partial, there is no map.
@NonNls
final class HtmlMap {

    static final String ANCHOR = "map";

    private static final int WIDTH = 1200;
    private static final int HEIGHT = 620;
    // The rectangles drawn: more would be too small to see, and most of the size of the file of a small profile
    static final int MAX_DRAWN = 2000;
    private static final int TITLE_HEIGHT = 16;
    private static final int MIN_TITLED_WIDTH = 48;
    private static final int MIN_TITLED_HEIGHT = 44;
    private static final int PADDING = 2;
    // About the width of a character of the texts, whose size is 11: a text is only written where it fits
    private static final double CHARACTER_WIDTH = 6.4;
    private static final int MIN_LABEL_HEIGHT = 16;
    private static final int MIN_LABEL_CHARACTERS = 7;

    // A class or interface; the key is null for those of a package that are too many to be drawn one by one
    private record Item(@NotNull MetricLevel level, @Nullable String key, @NotNull String name, double lines,
                        @NotNull Severity severity, int count) {
    }

    private record Group(@NotNull String name, double lines, @NotNull List<Item> items) {
    }

    private final HtmlReport report;
    private final Metric metric;
    private final Map<MetricLevel, Map<String, HotSpotGroup>> hotSpots;
    private final List<Item> items;

    private HtmlMap(final HtmlReport report, final Metric metric,
                    final Map<MetricLevel, Map<String, HotSpotGroup>> hotSpots, final List<Item> items) {
        this.report = report;
        this.metric = metric;
        this.hotSpots = hotSpots;
        this.items = items;
    }

    /// @return the map of the run, or `null` when it has no lines of code of two classes at least, or they may be partial
    static @Nullable HtmlMap of(final @NotNull HtmlReport report) {
        final Set<Metric> measured = new HashSet<>(report.run.getMetrics());
        measured.removeAll(report.run.getPartialMetrics());
        final boolean source = measured.contains(ClassMetrics.SOURCE_LINES_OF_CODE);
        final Metric ofClasses = source ? ClassMetrics.SOURCE_LINES_OF_CODE : ClassMetrics.LINES_OF_CODE;
        final Metric ofInterfaces = source ? InterfaceMetrics.SOURCE_LINES_OF_CODE : InterfaceMetrics.LINES_OF_CODE;
        if (!measured.contains(ofClasses) || report.run.getPartialMetrics().contains(ofInterfaces)) {
            return null;
        }
        final Map<MetricLevel, Map<String, HotSpotGroup>> hotSpots = new HashMap<>();
        for (HotSpotGroup group : report.groups) {
            hotSpots.computeIfAbsent(group.level(), level -> new HashMap<>()).put(group.element(), group);
        }
        final List<Item> items = new ArrayList<>();
        for (MetricLevel level : List.of(MetricLevel.CLASS, MetricLevel.INTERFACE)) {
            final MetricsResult results = report.run.getResults(level);
            final Metric metric = level == MetricLevel.CLASS ? ofClasses : ofInterfaces;
            for (String key : report.keysOf(level)) {
                final Double value = results.getValueForMetric(metric, key);
                if (value != null && value > 0) {
                    final HotSpotGroup group = hotSpots.getOrDefault(level, Map.of()).get(key);
                    items.add(new Item(level, key, report.nameOf(level, key), value,
                            group == null ? Severity.NONE : worst(group), 1));
                }
            }
        }
        return items.size() < 2 ? null : new HtmlMap(report, ofClasses, hotSpots, items);
    }

    private static Severity worst(final HotSpotGroup group) {
        Severity worst = group.hotSpot() == null ? Severity.NONE : group.hotSpot().severity();
        for (HotSpot method : group.methods()) {
            worst = method.severity().compareTo(worst) > 0 ? method.severity() : worst;
        }
        return worst;
    }

    // The packages, the largest first, with their classes, the largest first and those left out as one more
    private List<Group> packages() {
        // what has a hot spot is drawn before what is only larger
        final Set<Item> drawn = new HashSet<>(items.stream()
                .sorted(Comparator.comparing(Item::severity, Comparator.reverseOrder())
                        .thenComparing(Item::lines, Comparator.reverseOrder())
                        .thenComparing(Item::name).thenComparing(Item::level))
                .limit(MAX_DRAWN).toList());
        final Packages names = new Packages(report);
        final Map<String, List<Item>> byPackage = new TreeMap<>();
        for (Item item : items) {
            byPackage.computeIfAbsent(names.packageOf(item.key()), name -> new ArrayList<>()).add(item);
        }
        final List<Group> groups = new ArrayList<>();
        byPackage.forEach((name, all) -> {
            final List<Item> shown = new ArrayList<>(all.stream().filter(drawn::contains).toList());
            final List<Item> others = all.stream().filter(item -> !drawn.contains(item)).toList();
            if (!others.isEmpty()) {
                shown.add(new Item(MetricLevel.CLASS, null, "", others.stream().mapToDouble(Item::lines).sum(),
                        others.stream().map(Item::severity).max(Comparator.naturalOrder()).orElse(Severity.NONE),
                        others.size()));
            }
            shown.sort(Comparator.comparing(Item::lines, Comparator.reverseOrder()).thenComparing(Item::name)
                    .thenComparing(Item::level));
            groups.add(new Group(name, shown.stream().mapToDouble(Item::lines).sum(), shown));
        });
        groups.sort(Comparator.comparing(Group::lines, Comparator.reverseOrder()).thenComparing(Group::name));
        return groups;
    }

    void write(final @NotNull PrintWriter out) {
        final List<Group> packages = packages();
        Exporter.line(out, "<section class=\"map\" aria-labelledby=\"" + ANCHOR + "\">");
        Exporter.line(out, "<h2 id=\"" + ANCHOR + "\">" + HtmlReport.text("html.map") + "</h2>");
        Exporter.line(out, "<p class=\"note\">" + HtmlReport.text("html.map.note", metric.getDisplayName())
                + (report.content.hasTables() ? " " + HtmlReport.text("html.map.hint") : "") + "</p>");
        if (report.hotSpots.hasThresholds()) {
            Exporter.line(out, "<ul class=\"key\"><li><i class=\"error\"></i>" + HtmlReport.mark(Severity.ERROR)
                    + HtmlReport.text("summary.severity.error") + "</li><li><i class=\"warning\"></i>"
                    + HtmlReport.mark(Severity.WARNING) + HtmlReport.text("summary.severity.warning")
                    + "</li><li><i></i>" + HtmlReport.text("html.map.legend.none") + "</li></ul>");
        }
        Exporter.line(out, "<div class=\"drawing\">");
        // the colors are for a browser that does not take the style; the tables have the same data for a screen reader
        Exporter.line(out, "<svg viewBox=\"0 0 " + WIDTH + " " + HEIGHT
                + "\" font-size=\"11\" role=\"img\" aria-label=\"" + HtmlReport.text("html.map.accessible",
                NumberTexts.formatCount(items.size()), count(Severity.ERROR), count(Severity.WARNING))
                + "\">");
        final List<Treemap.Rect> boxes = Treemap.layout(
                packages.stream().mapToDouble(Group::lines).toArray(), new Treemap.Rect(0, 0, WIDTH, HEIGHT));
        for (int i = 0; i < boxes.size(); i++) {
            group(out, packages.get(i), boxes.get(i));
        }
        Exporter.line(out, "</svg>");
        Exporter.line(out, "</div>");
        Exporter.line(out, "</section>");
    }

    private String count(final Severity severity) {
        return NumberTexts.formatCount((int) items.stream().filter(item -> item.severity() == severity).count());
    }

    private void group(final PrintWriter out, final Group group, final Treemap.Rect box) {
        final boolean titled = box.width() >= MIN_TITLED_WIDTH && box.height() >= MIN_TITLED_HEIGHT;
        final String name = group.name().isEmpty() ? HtmlReport.text("map.default.package")
                : HtmlExporter.escape(group.name());
        final StringBuilder start = new StringBuilder("<g class=\"package\"><rect fill=\"#eef1f4\"")
                .append(bounds(box)).append("/><title>").append(name).append('\n')
                .append(HtmlReport.text("map.lines", NumberTexts.formatCount(group.lines()), group.lines()))
                .append("</title>");
        if (titled) {
            final String title = group.name().isEmpty() ? name
                    : HtmlExporter.escape(lastParts(group.name(), characters(box.width() - 2 * PADDING)));
            start.append("<text x=\"").append(number(box.x() + PADDING + 2)).append("\" y=\"")
                    .append(number(box.y() + 12)).append("\">").append(title).append("</text>");
        }
        Exporter.line(out, start);
        final double top = titled ? TITLE_HEIGHT : PADDING / 2.0;
        final List<Treemap.Rect> cells = Treemap.layout(group.items().stream().mapToDouble(Item::lines).toArray(),
                new Treemap.Rect(box.x() + PADDING / 2.0, box.y() + top, box.width() - PADDING,
                        box.height() - top - PADDING / 2.0));
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i).hasArea()) {
                Exporter.line(out, cell(group.items().get(i), cells.get(i)));
            }
        }
        Exporter.line(out, "</g>");
    }

    private String cell(final Item item, final Treemap.Rect rect) {
        final boolean linked = item.key() != null && report.hasTable(item.level());
        final String cssClass = HtmlReport.cssClass(item.severity());
        final StringBuilder cell = new StringBuilder(linked ? "<a href=\"#"
                // a rectangle is no stop of the Tab key, which would have thousands: the rows of the tables have them all
                + report.rowAnchor(item.level(), item.key()) + "\" tabindex=\"-1\"" : "<g")
                .append(cssClass.isEmpty() ? "" : " class=\"" + cssClass + '"').append("><rect fill=\"")
                .append(switch (item.severity()) {
                    case ERROR -> "#d03a3c";
                    case WARNING -> "#f0b429";
                    case NONE, OK -> "#d5dae1";
                }).append('"').append(bounds(rect)).append("/><title>")
                .append(HtmlExporter.escape(String.join("\n", tooltip(item)))).append("</title>");
        final String label = label(item, rect);
        if (!label.isEmpty()) {
            cell.append("<text x=\"").append(number(rect.x() + 4)).append("\" y=\"").append(number(rect.y() + 12))
                    .append("\">").append(HtmlExporter.escape(label)).append("</text>");
        }
        return cell.append(linked ? "</a>" : "</g>").toString();
    }

    // The whole name, the lines, and for a hot spot its severity and what is worst in it
    private List<String> tooltip(final Item item) {
        final List<String> tooltip = new ArrayList<>(4);
        tooltip.add(item.key() == null ? MetroBundle.message("html.map.others",
                NumberTexts.formatCount(item.count())) : item.name());
        tooltip.add(MetroBundle.message("map.lines", NumberTexts.formatCount(item.lines()), item.lines()));
        if (item.severity().isProblem()) {
            tooltip.add(HotSpotTexts.severity(item.severity()));
        }
        final HotSpotGroup group = item.key() == null ? null
                : hotSpots.getOrDefault(item.level(), Map.of()).get(item.key());
        if (group != null) {
            final HotSpot own = group.hotSpot();
            if (own != null) {
                tooltip.add(HtmlReport.inWords(own.mostExceeded(), own.acceptanceOf(own.mostExceeded())));
            }
            if (!group.methods().isEmpty()) {
                final HotSpot method = group.methods().getFirst();
                tooltip.add(HotSpotGroups.nameIn(method.element(), group.element()) + ": "
                        + HtmlReport.inWords(method.mostExceeded(), method.acceptanceOf(method.mostExceeded())));
                tooltip.add(HotSpotTexts.methods(group.methods()));
            }
        }
        return tooltip;
    }

    // The symbol of the severity and the short name, as much as fits; the symbol alone, or nothing, in a small rectangle
    private static String label(final Item item, final Treemap.Rect rect) {
        if (rect.height() < MIN_LABEL_HEIGHT) {
            return "";
        }
        final String symbol = item.severity().isProblem() ? HtmlReport.symbol(item.severity()) : "";
        final String text = (symbol.isEmpty() ? "" : symbol + ' ') + shortName(item);
        final int characters = characters(rect.width() - 6);
        if (text.length() <= characters) {
            return text;
        }
        if (characters >= symbol.length() + MIN_LABEL_CHARACTERS) {
            return firstCharacters(text, characters);
        }
        return characters >= 2 ? symbol : "";
    }

    private static String shortName(final Item item) {
        if (item.key() == null) {
            return "+" + NumberTexts.formatCount(item.count());
        }
        final String plain = RowKeys.plain(item.name());
        return plain.substring(plain.lastIndexOf('.') + 1);
    }

    private static int characters(final double width) {
        return (int) (width / CHARACTER_WIDTH);
    }

    // The start of the text with an ellipsis, without half of a character of two units
    private static String firstCharacters(final String text, final int characters) {
        final int end = characters - 1;
        return text.substring(0, Character.isHighSurrogate(text.charAt(end - 1)) ? end - 1 : end) + '…';
    }

    // The end of the name of a package, which tells it from the others: its last parts that fit, after an ellipsis, or
    // the end of the last one when not even that fits
    private static String lastParts(final String name, final int characters) {
        if (name.length() <= characters) {
            return name;
        }
        final int start = name.length() - Math.max(1, characters - 1);
        final int dot = name.indexOf('.', start);
        if (dot >= 0 && dot < name.length() - 1) {
            return '…' + name.substring(dot + 1);
        }
        return '…' + name.substring(Character.isLowSurrogate(name.charAt(start)) ? start + 1 : start);
    }

    private static String bounds(final Treemap.Rect rect) {
        // from the rounded edges, so that two rectangles side by side do not overlap nor leave a gap
        final double x = rounded(rect.x());
        final double y = rounded(rect.y());
        return " x=\"" + number(x) + "\" y=\"" + number(y) + "\" width=\"" + number(rounded(rect.x() + rect.width()) - x)
                + "\" height=\"" + number(rounded(rect.y() + rect.height()) - y) + '"';
    }

    private static double rounded(final double value) {
        return Math.rint(value * 10) / 10;
    }

    // With one decimal at most and a point, whatever the language
    private static String number(final double value) {
        final long tenths = Math.round(value * 10);
        return tenths % 10 == 0 ? Long.toString(tenths / 10) : tenths / 10 + "." + Math.abs(tenths % 10);
    }

    /// Tells the package of a class by the names of the run, as a snapshot has no code to ask: what is before its name,
    /// once out of the types that it is nested in and, when the run measured packages, out of any other name that is not
    /// one of them (a type that has no row, as an annotation).
    private static final class Packages {

        private final Set<String> types = new HashSet<>();
        private final Set<String> packages = new HashSet<>();

        private Packages(final HtmlReport report) {
            for (MetricLevel level : List.of(MetricLevel.CLASS, MetricLevel.INTERFACE)) {
                for (String key : report.run.getResults(level).getMeasuredObjects()) {
                    types.add(RowKeys.plain(key));
                }
            }
            packages.addAll(List.of(report.run.getResults(MetricLevel.PACKAGE).getMeasuredObjects()));
        }

        private String packageOf(final String key) {
            String name = enclosing(RowKeys.plain(key));
            while (types.contains(name)) {
                name = enclosing(name);
            }
            for (String candidate = name; !candidate.isEmpty(); candidate = enclosing(candidate)) {
                if (packages.contains(candidate)) {
                    return candidate;
                }
            }
            return name;
        }

        private static String enclosing(final String name) {
            final int dot = name.lastIndexOf('.');
            return dot < 0 ? "" : name.substring(0, dot);
        }
    }
}
