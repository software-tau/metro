package stau.metro.catalog;

import com.intellij.openapi.util.JDOMUtil;
import org.jdom.Element;
import org.jdom.JDOMException;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads {@code catalog/metrics-catalog.xml}.
 */
@SuppressWarnings("HardCodedStringLiteral")
public final class MetricCatalogLoader {

    private static final String KOTLIN = "kotlin";
    private static final Pattern PAGE = Pattern.compile("metricas/[a-z0-9-]+/[a-z0-9-]+");

    private MetricCatalogLoader() {
    }

    public static @NotNull List<MetricConcept> load(@NotNull InputStream in) throws CatalogFormatException {
        final Element root;
        try {
            root = JDOMUtil.load(in);
        } catch (JDOMException | IOException e) {
            throw new CatalogFormatException("Cannot parse metrics catalog", e);
        }
        final Set<String> conceptIds = new HashSet<>();
        final Set<String> metricIds = new HashSet<>();
        final List<MetricConcept> concepts = new ArrayList<>();
        for (Element conceptElement : root.getChildren("concept")) {
            final String id = required(conceptElement, "id", "concept");
            if (!conceptIds.add(id)) {
                throw new CatalogFormatException("Duplicate concept id: " + id);
            }
            final QualityAspect aspect = parseEnum(QualityAspect.class, required(conceptElement, "aspect", id), id);
            final Direction direction = parseEnum(Direction.class, required(conceptElement, "direction", id), id);
            final boolean essential = Boolean.parseBoolean(conceptElement.getAttributeValue("essential"));
            final List<String> ids = new ArrayList<>();
            final Map<String, Thresholds> thresholds = new LinkedHashMap<>();
            for (Element metricElement : conceptElement.getChildren("metric")) {
                final String metricId = required(metricElement, "id", id);
                if (!metricIds.add(metricId)) {
                    throw new CatalogFormatException("Metric " + metricId + " appears in more than one concept");
                }
                ids.add(metricId);
                final Double warn = optionalDouble(metricElement.getAttributeValue("warn"), metricId);
                final Double error = optionalDouble(metricElement.getAttributeValue("error"), metricId);
                if (warn != null || error != null) {
                    thresholds.put(metricId, new Thresholds(warn, error));
                }
            }
            if (ids.isEmpty()) {
                throw new CatalogFormatException("Concept " + id + " has no metrics");
            }
            final List<Reference> references = new ArrayList<>();
            for (Element refElement : conceptElement.getChildren("ref")) {
                references.add(new Reference(required(refElement, "title", id), required(refElement, "url", id)));
            }
            concepts.add(new MetricConcept(id, aspect, direction, essential, List.copyOf(ids), Map.copyOf(thresholds),
                    List.copyOf(references), kotlinOnly(conceptElement, id), notes(conceptElement, id),
                    page(conceptElement, id)));
        }
        return List.copyOf(concepts);
    }

    // language="kotlin": the one language a concept can be only of
    private static boolean kotlinOnly(Element conceptElement, String conceptId) throws CatalogFormatException {
        final String language = conceptElement.getAttributeValue("language");
        if (language != null && !language.equals(KOTLIN)) {
            throw new CatalogFormatException("Concept " + conceptId + ": unknown language '" + language + "'");
        }
        return language != null;
    }

    // notes="kotlin-init kotlin-file-class": names of shared notes, separated by spaces, none twice
    private static List<SharedNote> notes(Element conceptElement, String conceptId) throws CatalogFormatException {
        final String value = conceptElement.getAttributeValue("notes");
        if (value == null) {
            return List.of();
        }
        final List<SharedNote> notes = new ArrayList<>();
        for (String name : value.trim().split("\\s+")) {
            final SharedNote note = SharedNote.of(name);
            if (note == null) {
                throw new CatalogFormatException("Concept " + conceptId + ": unknown note '" + name + "'");
            }
            if (notes.contains(note)) {
                throw new CatalogFormatException("Concept " + conceptId + ": note '" + name + "' appears twice");
            }
            notes.add(note);
        }
        return List.copyOf(notes);
    }

    // page="metricas/<dir>/<slug>": it ends up in a link, so nothing else is taken
    private static @Nullable String page(Element conceptElement, String conceptId) throws CatalogFormatException {
        final String page = conceptElement.getAttributeValue("page");
        if (page != null && !PAGE.matcher(page).matches()) {
            throw new CatalogFormatException("Concept " + conceptId + ": invalid page '" + page + "'");
        }
        return page;
    }

    private static String required(Element element, @NonNls String attribute, String context)
            throws CatalogFormatException {
        final String value = element.getAttributeValue(attribute);
        if (value == null || value.isBlank()) {
            throw new CatalogFormatException(context + ": missing attribute '" + attribute + "'");
        }
        return value;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String conceptId)
            throws CatalogFormatException {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            throw new CatalogFormatException("Concept " + conceptId + ": unknown " + type.getSimpleName() + " '" + value + "'");
        }
    }

    private static @Nullable Double optionalDouble(@Nullable String value, String metricId)
            throws CatalogFormatException {
        if (value == null) {
            return null;
        }
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new CatalogFormatException("Metric " + metricId + ": invalid threshold '" + value + "'");
        }
    }
}
