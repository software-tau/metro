package stau.metro.run;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.util.ThrowableConvertor;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.AtomicFileWrite;
import stau.metro.profile.MetricRepository;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.RunSettings;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PushbackReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/// Writes a [MetricsRun] to a snapshot file (`.met`) and reads it back. The file is one `SNAPSHOT` element, with its
/// `format` (an integer: [#FORMAT] in the files this version writes, and 1 in a file without it), the profile name,
/// when known the key of the profile (`profile_key`, see [MetricsRun#profileKeyOf]; a file without it is told by the
/// profile name), the time stamp, the plugin version and, when known, the project and the scope (`scope` is the name the IDE shows,
/// in its language, and `scope_key` the identity of the scope, which does not depend on the language and is what a
/// comparison goes by; a file without the key is compared by the name). A run that left code of the project out
/// ([MetricsRun#getExcludedCode]) has its list in `excluded`, a pattern per line, and in `excluded_files` how many files
/// of the scope that was; a file without them left none out. The measurement options that were on in the run
/// ([MetricsRun#getOptions]) are in `options`, by their names ([RunSettings.Option#id]), with a space between them: the
/// attribute is empty when none was, and a file without it does not say. The element has a `FAILED_METRIC` element
/// per metric that failed in the run ([MetricsRun#getFailedMetrics]), a `PARTIAL_METRIC` per metric whose values may
/// be partial ([MetricsRun#getPartialMetrics]), and a `METRIC` element per metric with a value, which has a
/// `VALUE` per measured object, in the order of their keys (`measured`; a reading does not need that order, but
/// [#readColumn] keeps nothing of the values with it). The names of the elements and of the attributes are a
/// format: files of earlier versions must keep reading, and earlier versions skip the elements they do not know. A
/// change that an earlier version would misread raises the format, and a file of a format above [#FORMAT] is not
/// read. The files of the history ([RunHistory]) are the same document, compressed with GZIP.
public final class SnapshotFile {

    /// The format of the snapshots this version writes, and the highest it reads.
    public static final int FORMAT = 1;

    private static final Logger LOG = Logger.getInstance(SnapshotFile.class);

    // How much of the document is built before it is written out
    private static final int CHUNK = 1 << 16;

    // What a compressed file starts with, which no text does
    private static final byte[] GZIP_MAGIC = {0x1f, (byte) 0x8b};

    // Every how many elements within those of the root, mostly values, a reading checks whether it was cancelled
    private static final int CANCELLATION_CHECK = 1024;

    private static final Pattern ENTITY = Pattern.compile("&(#[0-9]+|#x[0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);");

    private SnapshotFile() {
    }

    public static void write(@NotNull MetricsRun run, @NotNull String fileName) throws IOException {
        write(run, Path.of(fileName), Files::newOutputStream);
    }

    /// Writes the snapshot compressed, for the runs that the plugin keeps for itself: some 17 times smaller, and read
    /// back as any other. The snapshots of the users stay as text, which Git and an editor understand.
    static void writeCompressed(@NotNull MetricsRun run, @NotNull Path file) throws IOException {
        write(run, file, temp -> new GZIPOutputStream(Files.newOutputStream(temp), CHUNK));
    }

    private static void write(MetricsRun run, Path file,
                              ThrowableConvertor<Path, OutputStream, IOException> opener) throws IOException {
        // Into a temporary file that takes the place of the snapshot only once complete: a failure halfway leaves the
        // previous snapshot in place
        AtomicFileWrite.writeAtomically(file.toAbsolutePath(), temp -> {
            try (OutputStream out = opener.convert(temp)) {
                write(run, out);
            }
        });
    }

    // The text of the snapshot, whether it is compressed (GZIP) or not
    private static @NotNull InputStream open(@NotNull Path file) throws IOException {
        final InputStream in = new BufferedInputStream(Files.newInputStream(file));
        try {
            in.mark(GZIP_MAGIC.length);
            final boolean compressed = Arrays.equals(GZIP_MAGIC, in.readNBytes(GZIP_MAGIC.length));
            in.reset();
            return compressed ? new GZIPInputStream(in, CHUNK) : in;
        } catch (IOException e) {
            in.close();
            throw e;
        }
    }

    static void write(@NotNull MetricsRun run, @NotNull OutputStream out) throws IOException {
        document(run, out);
        out.flush();
    }

    // The document goes out a piece at a time as it is built, so that the text of a large run is never held whole.
    // A piece ends with a whole element, so that no surrogate pair is split between two pieces
    @SuppressWarnings("HardCodedStringLiteral")
    private static void document(MetricsRun run, OutputStream out) throws IOException {
        final StringBuilder xml = new StringBuilder(CHUNK + 1024);
        xml.append("<?xml version='1.0' encoding='UTF-8'?>\n<SNAPSHOT");
        attribute(xml, "format", String.valueOf(FORMAT));
        attribute(xml, "profile", run.getProfileName() == null ? "" : run.getProfileName());
        final String profileKey = run.getProfileKey();
        if (profileKey != null) {
            attribute(xml, "profile_key", profileKey);
        }
        attribute(xml, "timestamp", run.getTimestamp().toString());
        attribute(xml, "version", run.getPluginVersion());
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
        if (!run.getExcludedCode().isEmpty()) {
            attribute(xml, "excluded", String.join("\n", run.getExcludedCode().patterns()));
            attribute(xml, "excluded_files", String.valueOf(run.getExcludedFiles()));
        }
        final Set<RunSettings.Option> options = run.getOptions();
        if (options != null) {
            attribute(xml, "options", options.stream().map(RunSettings.Option::id).sorted()
                    .collect(Collectors.joining(" ")));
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
                // in the order of the rows, which is that of the keys
                for (String measured : measuredObjects) {
                    final MetricsResult.Fraction fraction = results.getFractionForMetric(metric, measured);
                    if (fraction != null) {
                        xml.append("    <VALUE");
                        attribute(xml, "measured", measured);
                        attribute(xml, "numerator", String.valueOf(fraction.numerator()));
                        attribute(xml, "denominator", String.valueOf(fraction.denominator()));
                        xml.append("/>\n");
                        if (xml.length() >= CHUNK) {
                            writeOut(xml, out);
                        }
                    }
                }
                xml.append("  </METRIC>\n");
            }
        }
        xml.append("</SNAPSHOT>");
        writeOut(xml, out);
    }

    private static void writeOut(StringBuilder xml, OutputStream out) throws IOException {
        out.write(xml.toString().getBytes(StandardCharsets.UTF_8));
        xml.setLength(0);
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
    static @NotNull SnapshotReading read(@NotNull File file, @NotNull MetricRepository metrics) {
        final RunContent content = parse(file.toPath(), () -> new RunContent(metrics));
        return content.failure != null ? content.failure : content.reading();
    }

    /// The column of one metric in a snapshot: its total and its mean, as the footer of a results table gives them
    /// ([MetricsResult#getTotalForMetric], [MetricsResult#getAverageForMetric]), and the value of one element.
    ///
    /// @param timestamp the time stamp of the snapshot
    /// @param whole     whether the metric has all its values: it did not fail in the run, nor on some file of it
    /// @param value     the value of the element asked for; `null` if none was asked for or the snapshot has none
    public record Column(@NotNull TimeStamp timestamp, boolean whole, @Nullable Double total,
                         @Nullable Double average, @Nullable Double value) {
    }

    /// Reads one column of the snapshot in the file, with the values that [#read] would give for it, without
    /// keeping the values of the metric, nor those of the other metrics: to follow a column over many snapshots.
    ///
    /// @param element the key of the element whose value is wanted, or `null`
    /// @return `null` if [#read] would give no run for the file
    public static @Nullable Column readColumn(@NotNull Path file, @NotNull Metric metric, @Nullable String element) {
        return readColumnOfAny(file, metric, element == null ? List.of() : List.of(element));
    }

    /// Reads one column of the snapshot, as [#readColumn(Path, Metric, String)], with the value of an element that the
    /// snapshot may have under any of the keys ([MetricsRun#possibleKeys]): that of the first one it has.
    public static @Nullable Column readColumnOfAny(@NotNull Path file, @NotNull Metric metric,
                                                   @NotNull List<String> keys) {
        ColumnContent column = parse(file, () -> new ColumnContent(metric, keys, false));
        if (column.failure == null && !column.ordered) {
            // the values of the metric repeat an element, or are out of order, which no version writes: read again,
            // with each value kept by its element, as the run of a full reading has them
            column = parse(file, () -> new ColumnContent(metric, keys, true));
        }
        return column.failure != null ? null : column.column();
    }

    // The profile, the scope, the version of the plugin, the code left out and the options that the root element names
    @SuppressWarnings("HardCodedStringLiteral")
    private static void origin(MetricsRun run, UnaryOperator<String> attributes) {
        final String profile = attributes.apply("profile");
        run.setProfileName(profile == null ? "" : profile);
        run.setProfileKey(attributes.apply("profile_key"));
        run.setProjectName(attributes.apply("project"));
        run.setScopeName(attributes.apply("scope"));
        run.setScopeKey(attributes.apply("scope_key"));
        run.setPluginVersion(attributes.apply("version"));
        final String excluded = attributes.apply("excluded");
        if (excluded != null) {
            run.setExcluded(ExcludedCode.of(excluded.lines().toList()),
                    StringUtil.parseInt(attributes.apply("excluded_files"), 0));
        }
        final String options = attributes.apply("options");
        if (options != null) {
            // one that this version does not know is of a run of another version, which says so already
            final Set<String> ids = Set.copyOf(StringUtil.split(options, " "));
            run.setOptions(Stream.of(RunSettings.Option.values()).filter(option -> ids.contains(option.id()))
                    .collect(Collectors.toSet()));
        }
    }

    /// Reads only the root element of the snapshot in the file, not its values: a run with the time stamp, the
    /// profile and the scope of the file and no values, to tell which runs a history holds without reading them
    /// whole.
    ///
    /// @return `null` if the file cannot be read, is not a snapshot, or is of a format this version does not read
    @SuppressWarnings("HardCodedStringLiteral")
    public static @Nullable MetricsRun readHeader(@NotNull Path file) {
        try (InputStream in = open(file)) {
            final XMLStreamReader reader = inputFactory().createXMLStreamReader(in);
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

    // Without DTDs or external entities: a snapshot has none, and a file is not to make the reading fetch anything
    @SuppressWarnings("HardCodedStringLiteral")
    private static XMLInputFactory inputFactory() {
        final XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        // The JDK adds the text of each reference to a predefined entity, as the `&lt;` of `List&lt;String>`, to an
        // accumulated size of the document, which two limits (100,000 in recent JDKs) cap: a snapshot of a large
        // project goes beyond them. Without a DTD no entity can be declared, so those sizes only grow with the file;
        // the limits on how many entities expand stay, which no snapshot comes near
        for (String limit : List.of("jdk.xml.maxGeneralEntitySizeLimit", "jdk.xml.totalEntitySizeLimit")) {
            factory.setProperty(limit, 0);
        }
        return factory;
    }

    /// What a reading keeps of a snapshot, given to it element by element, in the order of the file.
    private abstract static class Content {

        /// Why the file gave nothing, as a failed reading; `null` if it was read
        @Nullable SnapshotReading failure = null;

        /// The root element, of a format this version reads and with a valid time stamp; before the other elements.
        abstract void root(@NotNull TimeStamp timestamp, @NotNull UnaryOperator<String> attributes);

        /// A `FAILED_METRIC` or `PARTIAL_METRIC` element, with its `metric_id` if it has one.
        abstract void listedMetric(@NotNull String element, @Nullable String metricId);

        /// A `METRIC` element, with its `metric_id` if it has one.
        ///
        /// @return whether its values are wanted
        abstract boolean metric(@Nullable String metricId);

        /// A value of the metric of the last `METRIC` element whose values are wanted.
        abstract void value(@NotNull String measured, double numerator, double denominator);

        /// A value of that metric that lacks an attribute or does not hold numbers, and is left out.
        abstract void droppedValue();
    }

    /// Reads the file into a content from `contents`. A file that is not well-formed is read again, repaired
    /// ([#repair]), into a new content; one that cannot be read either way gives a content with the failure. As
    /// when the whole document was loaded before its root was looked at, a file is read, or refused for its root,
    /// only if it is well-formed to its end.
    private static <C extends Content> @NotNull C parse(@NotNull Path file, @NotNull Supplier<C> contents) {
        final C content = contents.get();
        // decoded as UTF-8 whatever the XML declaration says, and a byte sequence that is not UTF-8 fails the reading
        try (Reader in = new InputStreamReader(open(file), StandardCharsets.UTF_8.newDecoder())) {
            parse(in, content, file);
            return content;
        } catch (XMLStreamException e) {
            if (e.getNestedException() instanceof IOException) {
                return unreadable(contents.get(), file, e);
            }
            LOG.info("The snapshot " + file + " is not well-formed: trying to repair it");
        } catch (IOException e) {
            return unreadable(contents.get(), file, e);
        }
        // Only then is the file held whole: repairing works on the text
        final String text;
        try (Reader in = new InputStreamReader(open(file), StandardCharsets.UTF_8.newDecoder())) {
            text = in.readAllAsString();
        } catch (IOException e) {
            return unreadable(contents.get(), file, e);
        }
        final C repaired = contents.get();
        try {
            parse(new StringReader(repair(text)), repaired, file);
            return repaired;
        } catch (XMLStreamException e) {
            return unreadable(contents.get(), file, e);
        }
    }

    private static <C extends Content> @NotNull C unreadable(@NotNull C content, @NotNull Path file,
                                                            @NotNull Exception e) {
        LOG.warn("Cannot read the snapshot " + file, e);
        content.failure = SnapshotReading.failed(SnapshotReading.Failure.UNREADABLE, null);
        return content;
    }

    /// Gives the content the elements of the document that a snapshot is made of: the root, the elements of the root
    /// that tell metrics, and the `VALUE` elements of a `METRIC`, all without a namespace (but the root) and at
    /// those places only, as a reading of the tree of the document took them. Reads on to the end of the document,
    /// so that one that is not well-formed fails whole.
    ///
    /// @throws XMLStreamException if the document is not well-formed
    @SuppressWarnings("HardCodedStringLiteral")
    private static void parse(@NotNull Reader in, @NotNull Content content, @NotNull Path file)
            throws XMLStreamException {
        final XMLStreamReader reader = inputFactory().createXMLStreamReader(withoutByteOrderMark(in));
        try {
            int event = reader.getEventType();
            while (event != XMLStreamConstants.START_ELEMENT && reader.hasNext()) {
                event = reader.next();
            }
            if (event != XMLStreamConstants.START_ELEMENT) {
                throw new XMLStreamException("No root element");
            }
            // Told only at the end, once the whole document turned out to be well-formed
            SnapshotReading refusal = null;
            String reason = null;
            final UnaryOperator<String> rootAttributes = attributes(reader);
            final String format = rootAttributes.apply("format");
            final String timestamp = rootAttributes.apply("timestamp");
            if (!"SNAPSHOT".equals(reader.getLocalName())) {
                refusal = SnapshotReading.failed(SnapshotReading.Failure.UNREADABLE, null);
                reason = "Not a snapshot";
            } else if (format != null && !isSupported(format)) {
                refusal = SnapshotReading.failed(SnapshotReading.Failure.UNSUPPORTED_FORMAT, format);
                reason = "Snapshot in the unsupported format '" + format + "'";
            } else if (timestamp == null) {
                refusal = SnapshotReading.failed(SnapshotReading.Failure.UNREADABLE, null);
                reason = "Snapshot without a time stamp";
            } else {
                TimeStamp parsed = null;
                try {
                    parsed = new TimeStamp(timestamp);
                } catch (DateTimeParseException e) {
                    refusal = SnapshotReading.failed(SnapshotReading.Failure.UNREADABLE, null);
                    reason = "Snapshot with an invalid time stamp '" + timestamp + "'";
                }
                if (parsed != null) {
                    content.root(parsed, rootAttributes);
                }
            }
            int depth = 1;
            // the id of the METRIC element open whose values are wanted, or null
            String valuesOf = null;
            // the elements inside those of the root, mostly values, read so far
            int inner = 0;
            while (reader.hasNext()) {
                event = reader.next();
                if (event == XMLStreamConstants.END_ELEMENT) {
                    if (depth == 2) {
                        valuesOf = null;
                    }
                    depth--;
                } else if (event == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    // a single METRIC element may hold the values of a whole project
                    if (depth > 2 && ++inner % CANCELLATION_CHECK == 0) {
                        ProgressManager.checkCanceled();
                    }
                    if (refusal != null || depth > 3 || !isEmpty(reader.getNamespaceURI())) {
                        continue;
                    }
                    final String name = reader.getLocalName();
                    if (depth == 3) {
                        if (valuesOf != null && "VALUE".equals(name)) {
                            value(reader, valuesOf, content);
                        }
                    } else if ("METRIC".equals(name)) {
                        ProgressManager.checkCanceled();
                        final String metricId = attribute(reader, "metric_id");
                        if (content.metric(metricId)) {
                            valuesOf = metricId;
                        }
                    } else if ("FAILED_METRIC".equals(name) || "PARTIAL_METRIC".equals(name)) {
                        content.listedMetric(name, attribute(reader, "metric_id"));
                    }
                }
            }
            if (refusal != null) {
                LOG.warn(reason + ": " + file);
                content.failure = refusal;
            }
        } finally {
            reader.close();
        }
    }

    // A file saved by an editor that starts it with a byte order mark reads as one without it, as it did when the
    // whole document was loaded; a reader of chars takes the mark for text before the root otherwise
    private static @NotNull Reader withoutByteOrderMark(@NotNull Reader in) throws XMLStreamException {
        final PushbackReader reader = new PushbackReader(in);
        try {
            final int first = reader.read();
            if (first != -1 && first != '\uFEFF') {
                reader.unread(first);
            }
        } catch (IOException e) {
            throw new XMLStreamException(e);
        }
        return reader;
    }

    @SuppressWarnings("HardCodedStringLiteral")
    private static void value(@NotNull XMLStreamReader reader, @NotNull String metricId, @NotNull Content content) {
        final String measured = attribute(reader, "measured");
        final String numerator = attribute(reader, "numerator");
        final String denominator = attribute(reader, "denominator");
        if (measured == null || numerator == null || denominator == null) {
            LOG.warn("Incomplete value of " + metricId + " in a snapshot: it is ignored");
            content.droppedValue();
            return;
        }
        try {
            content.value(measured, Double.parseDouble(numerator), Double.parseDouble(denominator));
        } catch (NumberFormatException e) {
            LOG.warn("Invalid value of " + metricId + " in a snapshot: it is ignored");
            content.droppedValue();
        }
    }

    // The attributes of the element the reader is at, by name; an attribute in a namespace is not one of them, as
    // in the tree of the document
    private static @NotNull UnaryOperator<String> attributes(@NotNull XMLStreamReader reader) {
        final Map<String, String> attributes = new HashMap<>();
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            if (isEmpty(reader.getAttributeNamespace(i))) {
                attributes.put(reader.getAttributeLocalName(i), reader.getAttributeValue(i));
            }
        }
        return attributes::get;
    }

    private static @Nullable String attribute(@NotNull XMLStreamReader reader, @NotNull String name) {
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            if (name.equals(reader.getAttributeLocalName(i)) && isEmpty(reader.getAttributeNamespace(i))) {
                return reader.getAttributeValue(i);
            }
        }
        return null;
    }

    private static boolean isEmpty(@Nullable String namespace) {
        return namespace == null || namespace.isEmpty();
    }

    /// Builds the run of the snapshot, with what was left out of it.
    private static final class RunContent extends Content {

        private final MetricRepository metrics;
        private final MetricsRun run = new MetricsRun();
        private final Set<String> unknown = new TreeSet<>();
        private final List<Metric> failed = new ArrayList<>();
        private final Set<Metric> partial = new HashSet<>();
        private final Map<String, Integer> discarded = new TreeMap<>();
        private int unidentified = 0;
        // the metric of the METRIC element whose values are read, and its id as the file gives it
        private @Nullable Metric metric = null;
        private @Nullable String metricId = null;

        RunContent(@NotNull MetricRepository metrics) {
            this.metrics = metrics;
        }

        @Override
        void root(@NotNull TimeStamp timestamp, @NotNull UnaryOperator<String> attributes) {
            run.setTimestamp(timestamp);
            origin(run, attributes);
        }

        @Override
        @SuppressWarnings("HardCodedStringLiteral")
        void listedMetric(@NotNull String element, @Nullable String metricId) {
            final Metric known = metricId == null ? null : metrics.getMetric(metricId);
            if (known == null) {
                if (metricId != null) {
                    unknown.add(metricId);
                }
            } else if ("FAILED_METRIC".equals(element)) {
                failed.add(known);
            } else {
                partial.add(known);
            }
        }

        @Override
        boolean metric(@Nullable String metricId) {
            if (metricId == null) {
                unidentified++;
                return false;
            }
            final Metric known = metrics.getMetric(metricId);
            if (known == null) {
                unknown.add(metricId);
                return false;
            }
            metric = known;
            this.metricId = metricId;
            return true;
        }

        @Override
        void value(@NotNull String measured, double numerator, double denominator) {
            final Metric current = Objects.requireNonNull(metric);
            run.getResults(current.getLevel()).postValue(current, measured, numerator, denominator);
        }

        @Override
        void droppedValue() {
            discarded.merge(Objects.requireNonNull(metricId), 1, Integer::sum);
            partial.add(Objects.requireNonNull(metric));
        }

        @NotNull SnapshotReading reading() {
            run.setFailedMetrics(failed);
            run.setPartialMetrics(partial);
            return SnapshotReading.read(run, unknown, unidentified, discarded);
        }
    }

    /// Works out one column of the snapshot as its values go by, with what [MetricsResult] would give for it.
    ///
    /// A snapshot written by this plugin has the values of a metric in one `METRIC` element, in the strict order of
    /// the keys of their elements ([#write]), so that no element repeats and adding the values as they come adds
    /// them in the order of the rows. A file that breaks that order is told by [#ordered], and is read again
    /// `exact`: with the values of the metric kept by element, so that a repeated element has its last value, and
    /// added in the order of the rows, as in a full reading.
    private static final class ColumnContent extends Content {

        private final Metric metric;
        // the keys that the element asked for may have, and the place among them of the one found first so far
        private final List<String> keys;
        private int found;
        private final @Nullable MetricsResult exact;
        private @Nullable TimeStamp timestamp = null;
        private boolean whole = true;
        /// Whether the values of the metric came, so far, in one element and in the order of their keys
        boolean ordered = true;
        private boolean seen = false;
        private @Nullable String last = null;
        // the sums of the values, of the numerators and of the denominators, and how many values there were; a
        // ratio of nothing (denominator 0) has a numerator and a denominator but no value
        private final CompensatedSum sum = new CompensatedSum();
        private int count = 0;
        private double numerators = 0.0;
        private double denominators = 0.0;
        private @Nullable Double value = null;

        ColumnContent(@NotNull Metric metric, @NotNull List<String> keys, boolean exact) {
            this.metric = metric;
            this.keys = keys;
            found = keys.size();
            this.exact = exact ? new MetricsResult() : null;
        }

        @Override
        void root(@NotNull TimeStamp timestamp, @NotNull UnaryOperator<String> attributes) {
            this.timestamp = timestamp;
        }

        @Override
        void listedMetric(@NotNull String element, @Nullable String metricId) {
            whole &= !metric.getId().equals(metricId);
        }

        @Override
        boolean metric(@Nullable String metricId) {
            if (!metric.getId().equals(metricId)) {
                return false;
            }
            if (exact != null) {
                return true;
            }
            if (seen) {
                ordered = false;
            }
            seen = true;
            last = null;
            return ordered;
        }

        @Override
        void value(@NotNull String measured, double numerator, double denominator) {
            if (exact != null) {
                exact.postValue(metric, measured, numerator, denominator);
                return;
            }
            if (!ordered || last != null && measured.compareTo(last) <= 0) {
                ordered = false;
                return;
            }
            last = measured;
            final Double quotient = new MetricsResult.Fraction(numerator, denominator).value();
            numerators += numerator;
            denominators += denominator;
            if (quotient != null) {
                sum.add(quotient);
                count++;
            }
            final int place = keys.indexOf(measured);
            if (place >= 0 && place < found) {
                found = place;
                value = quotient;
            }
        }

        @Override
        void droppedValue() {
            whole = false;
        }

        @NotNull Column column() {
            final TimeStamp read = Objects.requireNonNull(timestamp);
            if (exact != null) {
                return new Column(read, whole, exact.getTotalForMetric(metric), exact.getAverageForMetric(metric),
                        keys.stream().map(key -> exact.getFractionForMetric(metric, key)).filter(Objects::nonNull)
                                .findFirst().map(MetricsResult.Fraction::value).orElse(null));
            }
            final Double total = MetricsResult.hasTotal(metric) && count > 0 ? sum.value() : null;
            final Double average = !MetricsResult.hasAverage(metric) ? null : switch (metric.getAggregation()) {
                case NONE -> null;
                case RATIO -> denominators == 0.0 ? null : numerators / denominators;
                case SUM, AVERAGE -> count == 0 ? null : sum.value() / count;
            };
            return new Column(read, whole, total, average, value);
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
