package stau.metro.core;

import stau.metro.catalog.CatalogTestSupport;
import stau.metro.testutil.PlainTestCase;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/// Every metric id is `<level>.<name>`: the level prefix agrees with the metric and the name is lower-case kebab.
public class MetricIdFormatTest extends PlainTestCase {

    private static final Pattern FORMAT = Pattern.compile(
            "^(method|class|interface|package|package-recursive|module|project|filetype)\\.[a-z0-9]+(-[a-z0-9]+)*$");

    public void testEveryIdHasTheLevelPrefixAndKebabName() {
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            final String id = metric.getId();
            assertTrue("Bad id format: " + id, FORMAT.matcher(id).matches());
            assertEquals("Prefix of " + id, expectedPrefix(metric), id.substring(0, id.indexOf('.')));
        }
    }

    public void testIdsAreUnique() {
        final Set<String> seen = new HashSet<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            assertTrue("Duplicate id: " + metric.getId(), seen.add(metric.getId()));
        }
    }

    private static String expectedPrefix(Metric metric) {
        if (metric.isRecursive()) {
            return "package-recursive";
        }
        return metric.getLevel() == MetricLevel.FILE_TYPE
                ? "filetype"
                : metric.getLevel().name().toLowerCase(Locale.ROOT);
    }
}
