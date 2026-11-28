package stau.metro.profile;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.JDOMUtil;
import org.jdom.Element;
import org.jdom.JDOMException;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The XML form of a {@link MetricsProfile}: one {@code METRICS_PROFILE} element with a {@code METRIC} child per
 * metric. The attribute names identify saved profiles and never change.
 */
final class MetricsProfileXml {

    private static final Logger LOG = Logger.getInstance(MetricsProfileXml.class);

    @NonNls
    private static final String OFF = "off";
    @NonNls
    private static final String ROOT_ELEMENT = "METRICS_PROFILE";

    private MetricsProfileXml() {
    }

    @SuppressWarnings("HardCodedStringLiteral")
    static @Nullable MetricsProfile read(File file, MetricRepository metrics) {
        final Element profileRoot;
        try {
            profileRoot = JDOMUtil.load(file.toPath());
        } catch (JDOMException | IOException e) {
            LOG.warn("Cannot read metrics profile " + file, e);
            return null;
        }
        final String profileName = profileRoot.getAttributeValue("name");
        if (!ROOT_ELEMENT.equals(profileRoot.getName()) || profileName == null || profileName.isBlank()) {
            LOG.warn("Not a metrics profile: " + file);
            return null;
        }
        final List<MetricInstance> profileMetrics = new ArrayList<>(200);
        final Map<String, Element> unloaded = new LinkedHashMap<>();
        for (Element metricElement : profileRoot.getChildren("METRIC")) {
            final MetricInstance metric = parseMetric(metricElement, metrics);
            if (metric != null) {
                profileMetrics.add(metric);
            } else {
                final String metricId = metricElement.getAttributeValue("metricId");
                if (metricId != null) {
                    unloaded.put(metricId, metricElement.clone());
                }
            }
        }
        return new MetricsProfile(profileName, profileMetrics, unloaded);
    }

    @SuppressWarnings("HardCodedStringLiteral")
    static void write(MetricsProfile profile, File file) throws IOException {
        final Element root = new Element(ROOT_ELEMENT);
        // The stored name, not getName(): that one follows the plugin language for prebuilt profiles
        root.setAttribute("name", profile.storedName());
        for (MetricInstance metric : profile.getMetricInstances()) {
            root.addContent(metricElement(metric));
        }
        for (Element unloaded : profile.unloadedMetricElements()) {
            root.addContent(unloaded.clone());
        }
        // Escapes the attributes and writes UTF-8
        AtomicFileWrite.writeAtomically(file.toPath(), temp -> JDOMUtil.write(root, temp));
    }

    @SuppressWarnings("HardCodedStringLiteral")
    static Element metricElement(MetricInstance metric) {
        final Element element = new Element("METRIC");
        element.setAttribute("metricId", metric.getMetric().getId());
        element.setAttribute("enabled", String.valueOf(metric.isEnabled()));
        for (Side side : Side.values()) {
            for (ThresholdLevel level : ThresholdLevel.values()) {
                switch (metric.getThreshold(side, level)) {
                    case ThresholdSetting.Custom custom ->
                            element.setAttribute(attributeName(side, level), String.valueOf(custom.value()));
                    case ThresholdSetting.Off _ -> element.setAttribute(attributeName(side, level), OFF);
                    case ThresholdSetting.Inherit _ -> {
                        // inheriting is the absence of the attribute
                    }
                }
            }
        }
        return element;
    }

    @SuppressWarnings("HardCodedStringLiteral")
    static @Nullable MetricInstance parseMetric(Element metricElement, MetricRepository metrics) {
        final String metricId = metricElement.getAttributeValue("metricId");
        final Metric metric = metricId == null ? null : metrics.getMetric(metricId);
        if (metric == null) {
            return null;
        }
        final MetricInstance metricInstance = new MetricInstance(metric);
        metricInstance.setEnabled("true".equals(metricElement.getAttributeValue("enabled")));
        for (Side side : Side.values()) {
            for (ThresholdLevel level : ThresholdLevel.values()) {
                metricInstance.setThreshold(side, level, readThreshold(metricElement, side, level));
            }
        }
        return metricInstance;
    }

    @SuppressWarnings("HardCodedStringLiteral")
    static String attributeName(Side side, ThresholdLevel level) {
        return (level == ThresholdLevel.WARNING ? "warn" : "error") + (side == Side.ABOVE ? "Above" : "Below");
    }

    @SuppressWarnings("HardCodedStringLiteral")
    private static ThresholdSetting readThreshold(Element metricElement, Side side, ThresholdLevel level) {
        final String value = metricElement.getAttributeValue(attributeName(side, level));
        if (value == null) {
            return ThresholdSetting.INHERIT;
        }
        if (OFF.equals(value)) {
            return ThresholdSetting.OFF;
        }
        final Double parsed = parseDouble(value);
        if (parsed == null) {
            LOG.warn("Invalid threshold '" + value + "' for " + metricElement.getAttributeValue("metricId"));
            return ThresholdSetting.INHERIT;
        }
        return new ThresholdSetting.Custom(parsed);
    }

    private static @Nullable Double parseDouble(@NotNull String value) {
        try {
            final double parsed = Double.parseDouble(value);
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
