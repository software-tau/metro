package stau.metro.baseline;

import com.intellij.openapi.diagnostic.Logger;
import org.jdom.Element;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/// The acceptances as the XML of `.idea/stau-metro-baseline.xml`, meant to be reviewed in diffs: one `accepted` element
/// per acceptance, by element and then by metric id, with the value written so that it reads back to the same number
/// (a whole value without decimals) and the reason only when there is one. The version of the plugin that last took a
/// baseline from a run ([Acceptances#getPluginVersion]) is written once, so that a new version changes one line.
///
/// ```xml
/// <component name="StauMetroBaseline" formatVersion="1" pluginVersion="0.2.0">
///   <accepted element="com.acme.Parser.parse(String)" metric="method.cc" value="23" reason="Generated grammar" />
/// </component>
/// ```
public final class BaselineXml {

    /// The version of the format.
    public static final int FORMAT_VERSION = 1;

    static final @NonNls String FORMAT_VERSION_ATTRIBUTE = "formatVersion";
    static final @NonNls String PLUGIN_VERSION_ATTRIBUTE = "pluginVersion";
    static final @NonNls String ACCEPTED = "accepted";
    static final @NonNls String ELEMENT = "element";
    static final @NonNls String METRIC = "metric";
    static final @NonNls String VALUE = "value";
    static final @NonNls String REASON = "reason";

    private static final Logger LOG = Logger.getInstance(BaselineXml.class);

    // The largest magnitude written without decimals: beyond it a double has no fraction, but a long may not hold it
    private static final double WHOLE_LIMIT = 1e15;

    private BaselineXml() {
    }

    /// What the state of the component holds.
    ///
    /// @param acceptances   the acceptances that could be read
    /// @param unread        the elements that could not, as they are, to be written back
    /// @param unknownFormat whether the format is one this version does not know, so that writing it back could lose
    ///                      something
    record Reading(@NotNull Acceptances acceptances, @NotNull List<Element> unread, boolean unknownFormat) {
    }

    /// @return the state of the component: empty when there are no acceptances, so that the platform deletes the file
    public static @NotNull Element write(@NotNull Acceptances acceptances) {
        return write(acceptances, List.of());
    }

    /// @param unread what goes after the acceptances as it is ([Reading#unread])
    static @NotNull Element write(@NotNull Acceptances acceptances, @NotNull List<Element> unread) {
        final Element state = new Element("state");
        if (acceptances.isEmpty() && unread.isEmpty()) {
            return state;
        }
        state.setAttribute(FORMAT_VERSION_ATTRIBUTE, String.valueOf(FORMAT_VERSION));
        if (acceptances.getPluginVersion() != null) {
            state.setAttribute(PLUGIN_VERSION_ATTRIBUTE, acceptances.getPluginVersion());
        }
        for (Acceptance acceptance : acceptances.all()) {
            final Element element = new Element(ACCEPTED);
            element.setAttribute(ELEMENT, acceptance.element());
            element.setAttribute(METRIC, acceptance.metricId());
            element.setAttribute(VALUE, formatValue(acceptance.value()));
            if (acceptance.reason() != null) {
                element.setAttribute(REASON, acceptance.reason());
            }
            state.addContent(element);
        }
        unread.forEach(element -> state.addContent(element.clone()));
        return state;
    }

    /// Reads the acceptances of the state of the component. A newer format is read as far as it can be; an entry
    /// without an element, a metric or a number as its value is left out. Both are logged.
    ///
    /// @param origin what the state comes from, for the log
    public static @NotNull Acceptances read(@NotNull Element state, @NotNull String origin) {
        return reading(state, origin).acceptances();
    }

    /// Reads the state as [#read] does, with what is left out.
    static @NotNull Reading reading(@NotNull Element state, @NotNull String origin) {
        final String version = state.getAttributeValue(FORMAT_VERSION_ATTRIBUTE);
        final boolean unknownFormat = version != null
                && !String.valueOf(FORMAT_VERSION).equals(version.strip());
        if (unknownFormat) {
            LOG.warn("The baseline of " + origin + " has format version " + version + "; this version of Stau Metro "
                    + "reads version " + FORMAT_VERSION + ", as far as it can");
        }
        final List<Acceptance> read = new ArrayList<>();
        final List<Element> unread = new ArrayList<>();
        for (Element child : state.getChildren()) {
            if (!ACCEPTED.equals(child.getName())) {
                unread.add(child.clone());
                continue;
            }
            final String element = child.getAttributeValue(ELEMENT);
            final String metric = child.getAttributeValue(METRIC);
            final Double value = parseValue(child.getAttributeValue(VALUE));
            if (element == null || element.isEmpty() || metric == null || metric.isBlank() || value == null) {
                LOG.warn("An acceptance of the baseline of " + origin + " is left out: element " + element
                        + ", metric " + metric + ", value " + child.getAttributeValue(VALUE));
                unread.add(child.clone());
                continue;
            }
            read.add(new Acceptance(metric.strip(), element, value, child.getAttributeValue(REASON)));
        }
        return new Reading(Acceptances.of(read, state.getAttributeValue(PLUGIN_VERSION_ATTRIBUTE)),
                List.copyOf(unread), unknownFormat);
    }

    /// @return a whole value without decimals (`23`, `-1`), any other one as Java writes a double, which reads back to
    ///         the same number
    static @NonNls @NotNull String formatValue(double value) {
        if (value == Math.rint(value) && Math.abs(value) < WHOLE_LIMIT) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    // Null for a missing, malformed or NaN value
    private static Double parseValue(String text) {
        if (text == null) {
            return null;
        }
        try {
            final double value = Double.parseDouble(text.strip());
            return Double.isNaN(value) ? null : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
