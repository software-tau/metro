package stau.metro.run;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.JDOMUtil;
import org.jdom.Element;
import org.jdom.JDOMException;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.AtomicFileWrite;
import stau.metro.profile.MetricRepository;
import stau.metro.profile.MetricsProfileRepository;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/// Writes a [MetricsRun] to a snapshot file (`.met`) and reads it back. The file is one `SNAPSHOT` element, with its
/// `format` (an integer: [#FORMAT] in the files this version writes, and 1 in a file without it), the profile name,
/// when known the key of the profile (`profile_key`, see [MetricsRun#profileKeyOf]; a file without it is told by the
/// profile name), the time stamp, the plugin version and, when known, the project and the scope (`scope` is the name the IDE shows,
/// in its language, and `scope_key` the identity of the scope, which does not depend on the language and is what a
/// comparison goes by; a file without the key is compared by the name); it has a `FAILED_METRIC` element
/// per metric that failed in the run ([MetricsRun#getFailedMetrics]), a `PARTIAL_METRIC` per metric whose values may
/// be partial ([MetricsRun#getPartialMetrics]), and a `METRIC` element per metric with a value, which has a
/// `VALUE` per measured object. The names of the elements and of the attributes are a format: files of earlier
/// versions must keep reading, and earlier versions skip the elements they do not know. A change that an earlier
/// version would misread raises the format, and a file of a format above [#FORMAT] is not read.
public final class SnapshotFile {

    /// The format of the snapshots this version writes, and the highest it reads.
    public static final int FORMAT = 1;

    private static final Logger LOG = Logger.getInstance(SnapshotFile.class);

    private static final Pattern ENTITY = Pattern.compile("&(#[0-9]+|#x[0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);");

    private SnapshotFile() {
    }

    public static void write(@NotNull MetricsRun run, @NotNull String fileName) throws IOException {
        // The whole document is built before the file is touched: a failure leaves the previous snapshot in place
        final byte[] document = document(run);
        AtomicFileWrite.writeAtomically(Path.of(fileName).toAbsolutePath(), temp -> Files.write(temp, document));
    }

    static void write(@NotNull MetricsRun run, @NotNull OutputStream out) throws IOException {
        out.write(document(run));
        out.flush();
    }

    @SuppressWarnings("HardCodedStringLiteral")
    private static byte[] document(MetricsRun run) {
        final StringBuilder xml = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?>\n<SNAPSHOT");
        attribute(xml, "format", String.valueOf(FORMAT));
        attribute(xml, "profile", run.getProfileName() == null ? "" : run.getProfileName());
        final String profileKey = run.getProfileKey();
        if (profileKey != null) {
            attribute(xml, "profile_key", profileKey);
        }
        attribute(xml, "timestamp", run.getTimestamp().toString());
        attribute(xml, "version", PluginVersion.get());
        final String projectName = run.getProjectName();
        if (projectName != null) {
            attribute(xml, "project", projectName);
        }
        final String scopeName = run.getScopeName();
        if (scopeName != null) {
            attribute(xml, "scope", scopeName);
        }
        final String scopeKey = run.getScopeKey();
        if (scopeKey != null) {
            attribute(xml, "scope_key", scopeKey);
        }
        xml.append(">\n");
        metricIds(xml, "FAILED_METRIC", run.getFailedMetrics());
        metricIds(xml, "PARTIAL_METRIC", run.getPartialMetrics());
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult results = run.getResults(level);
            final String[] measuredObjects = results.getMeasuredObjects();
            for (Metric metric : results.getMetrics()) {
                xml.append("  <METRIC");
                attribute(xml, "metric_id", metric.getId());
                xml.append(">\n");
                for (String measured : measuredObjects) {
                    final MetricsResult.Fraction fraction = results.getFractionForMetric(metric, measured);
                    if (fraction != null) {
                        xml.append("    <VALUE");
                        attribute(xml, "measured", measured);
                        attribute(xml, "numerator", String.valueOf(fraction.numerator()));
                        attribute(xml, "denominator", String.valueOf(fraction.denominator()));
                        xml.append("/>\n");
                    }
                }
                xml.append("  </METRIC>\n");
            }
        }
        xml.append("</SNAPSHOT>");
        return xml.toString().getBytes(StandardCharsets.UTF_8);
    }

    // One empty element per metric, by id, in the order of the ids
    @SuppressWarnings("HardCodedStringLiteral")
    private static void metricIds(StringBuilder xml, @NonNls String element, Collection<Metric> metrics) {
        metrics.stream().map(Metric::getId).sorted().forEach(id -> {
            xml.append("  <").append(element);
            attribute(xml, "metric_id", id);
            xml.append("/>\n");
        });
    }

    private static void attribute(StringBuilder xml, @NonNls String name, String value) {
        xml.append(' ').append(name).append("=\"");
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            switch (c) {
                case '&' -> xml.append("&amp;");
                case '<' -> xml.append("&lt;");
                case '"' -> xml.append("&quot;");
                case '\n' -> xml.append("&#10;");
                case '\r' -> xml.append("&#13;");
                case '\t' -> xml.append("&#9;");
                default -> xml.append(c);
            }
        }
        xml.append('"');
    }

    /// Reads the snapshot in the file; see [SnapshotReading] for what it gives back.
    public static @NotNull SnapshotReading read(@NotNull File file) {
        return read(file, MetricsProfileRepository.getInstance());
    }

    /// Metrics the repository does not know, and values that cannot be read, are left out of the run and told in the
    /// reading: a malformed value is dropped alone, the other values of its metric are kept, and the metric is
    /// marked as partial. A file of a format above [#FORMAT] is not read.
    @SuppressWarnings("HardCodedStringLiteral")
    static @NotNull SnapshotReading read(@NotNull File file, @NotNull MetricRepository metrics) {
        final Element root = load(file);
        if (root == null || !"SNAPSHOT".equals(root.getName())) {
            LOG.warn("Not a snapshot: " + file);
            return SnapshotReading.failed(SnapshotReading.Failure.UNREADABLE, null);
        }
        final String format = root.getAttributeValue("format");
        if (format != null && !isSupported(format)) {
            LOG.warn("Snapshot in the unsupported format '" + format + "': " + file);
            return SnapshotReading.failed(SnapshotReading.Failure.UNSUPPORTED_FORMAT, format);
        }
        final String timestamp = root.getAttributeValue("timestamp");
        if (timestamp == null) {
            LOG.warn("Snapshot without a time stamp: " + file);
            return SnapshotReading.failed(SnapshotReading.Failure.UNREADABLE, null);
        }
        final MetricsRun run = new MetricsRun();
        try {
            run.setTimestamp(new TimeStamp(timestamp));
        } catch (DateTimeParseException e) {
            LOG.warn("Snapshot with an invalid time stamp '" + timestamp + "': " + file);
            return SnapshotReading.failed(SnapshotReading.Failure.UNREADABLE, null);
        }
        origin(run, root::getAttributeValue);
        final Set<String> unknown = new TreeSet<>();
        final Set<Metric> partial = new HashSet<>(knownMetrics(root, "PARTIAL_METRIC", metrics, unknown));
        run.setFailedMetrics(knownMetrics(root, "FAILED_METRIC", metrics, unknown));
        final Map<String, Integer> discarded = new TreeMap<>();
        int unidentified = 0;
        for (Element metricElement : root.getChildren("METRIC")) {
            final String metricId = metricElement.getAttributeValue("metric_id");
            if (metricId == null) {
                unidentified++;
                continue;
            }
            final Metric metric = metrics.getMetric(metricId);
            if (metric == null) {
                unknown.add(metricId);
                continue;
            }
            final int dropped = readValues(metricElement, metric, run.getResults(metric.getLevel()));
            if (dropped > 0) {
                discarded.merge(metricId, dropped, Integer::sum);
                partial.add(metric);
            }
        }
        run.setPartialMetrics(partial);
        return SnapshotReading.read(run, unknown, unidentified, discarded);
    }

    // The profile and the scope the root element names
    @SuppressWarnings("HardCodedStringLiteral")
    private static void origin(MetricsRun run, UnaryOperator<String> attributes) {
        final String profile = attributes.apply("profile");
        run.setProfileName(profile == null ? "" : profile);
        run.setProfileKey(attributes.apply("profile_key"));
        run.setProjectName(attributes.apply("project"));
        run.setScopeName(attributes.apply("scope"));
        run.setScopeKey(attributes.apply("scope_key"));
    }

    /// Reads only the root element of the snapshot in the file, not its values: a run with the time stamp, the
    /// profile and the scope of the file and no values, to tell which runs a history holds without reading them
    /// whole.
    ///
    /// @return `null` if the file cannot be read, is not a snapshot, or is of a format this version does not read
    @SuppressWarnings("HardCodedStringLiteral")
    public static @Nullable MetricsRun readHeader(@NotNull Path file) {
        final XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try (InputStream in = Files.newInputStream(file)) {
            final XMLStreamReader reader = factory.createXMLStreamReader(in);
            try {
                int event = reader.getEventType();
                while (event != XMLStreamConstants.START_ELEMENT && reader.hasNext()) {
                    event = reader.next();
                }
                if (event != XMLStreamConstants.START_ELEMENT || !"SNAPSHOT".equals(reader.getLocalName())) {
                    return null;
                }
                final UnaryOperator<String> attributes = name -> reader.getAttributeValue(null, name);
                final String format = attributes.apply("format");
                final String timestamp = attributes.apply("timestamp");
                if (format != null && !isSupported(format) || timestamp == null) {
                    return null;
                }
                final MetricsRun run = new MetricsRun();
                run.setTimestamp(new TimeStamp(timestamp));
                origin(run, attributes);
                return run;
            } finally {
                reader.close();
            }
        } catch (IOException | XMLStreamException | DateTimeParseException e) {
            LOG.info("Cannot read the header of the snapshot " + file + ": " + e);
            return null;
        }
    }

    // An integer from 1 to FORMAT
    private static boolean isSupported(String format) {
        try {
            final int number = Integer.parseInt(format.trim());
            return number >= 1 && number <= FORMAT;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // The metrics the elements name that the repository knows; the ids of the ones it does not know go to `unknown`
    @SuppressWarnings("HardCodedStringLiteral")
    private static List<Metric> knownMetrics(Element root, String element, MetricRepository metrics,
                                             Set<String> unknown) {
        final List<Metric> known = new ArrayList<>();
        for (Element child : root.getChildren(element)) {
            final String metricId = child.getAttributeValue("metric_id");
            final Metric metric = metricId == null ? null : metrics.getMetric(metricId);
            if (metric != null) {
                known.add(metric);
            } else if (metricId != null) {
                unknown.add(metricId);
            }
        }
        return known;
    }

    /// @return how many values of the metric were malformed and left out
    @SuppressWarnings("HardCodedStringLiteral")
    private static int readValues(Element metricElement, Metric metric, MetricsResult results) {
        int dropped = 0;
        for (Element valueElement : metricElement.getChildren("VALUE")) {
            final String measured = valueElement.getAttributeValue("measured");
            final String numerator = valueElement.getAttributeValue("numerator");
            final String denominator = valueElement.getAttributeValue("denominator");
            if (measured == null || numerator == null || denominator == null) {
                LOG.warn("Incomplete value of " + metric.getId() + " in a snapshot: it is ignored");
                dropped++;
                continue;
            }
            try {
                results.postValue(metric, measured, Double.parseDouble(numerator), Double.parseDouble(denominator));
            } catch (NumberFormatException e) {
                LOG.warn("Invalid value of " + metric.getId() + " in a snapshot: it is ignored");
                dropped++;
            }
        }
        return dropped;
    }

    @Nullable
    private static Element load(File file) {
        final String text;
        try {
            text = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("Cannot read the snapshot " + file, e);
            return null;
        }
        try {
            return JDOMUtil.load(new StringReader(text));
        } catch (JDOMException | IOException e) {
            LOG.info("The snapshot " + file + " is not well-formed: trying to repair it");
        }
        try {
            return JDOMUtil.load(new StringReader(repair(text)));
        } catch (JDOMException | IOException e) {
            LOG.warn("Cannot read the snapshot " + file, e);
            return null;
        }
    }

    // Escapes what a value may hold unescaped, as a `<` in a method signature or a lone `&`: inside the quotes of an
    // attribute. Works on chars, so a surrogate pair is copied as it is.
    private static String repair(String text) {
        final StringBuilder out = new StringBuilder(text.length() + 16);
        int i = 0;
        while (i < text.length()) {
            final char c = text.charAt(i);
            if (c != '<') {
                out.append(c);
                i++;
                continue;
            }
            // comments, CDATA sections and declarations are copied up to their end
            final String end = text.startsWith("<!--", i) ? "-->"
                    : text.startsWith("<![CDATA[", i) ? "]]>"
                    : text.startsWith("<?", i) ? "?>" : null;
            if (end != null) {
                final int close = text.indexOf(end, i);
                final int stop = close < 0 ? text.length() : close + end.length();
                out.append(text, i, stop);
                i = stop;
                continue;
            }
            // a tag: up to its closing `>`, which is not inside quotes
            char quote = 0;
            out.append(c);
            i++;
            while (i < text.length()) {
                final char t = text.charAt(i);
                if (quote == 0) {
                    out.append(t);
                    i++;
                    if (t == '"' || t == '\'') {
                        quote = t;
                    } else if (t == '>') {
                        break;
                    }
                } else if (t == quote) {
                    out.append(t);
                    i++;
                    quote = 0;
                } else if (t == '<') {
                    out.append("&lt;");
                    i++;
                } else if (t == '&' && !ENTITY.matcher(text).region(i, text.length()).lookingAt()) {
                    out.append("&amp;");
                    i++;
                } else {
                    out.append(t);
                    i++;
                }
            }
        }
        return out.toString();
    }
}
