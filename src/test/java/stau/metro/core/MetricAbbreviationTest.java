package stau.metro.core;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.i18n.StauLocale;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MetricAbbreviationTest extends BasePlatformTestCase {

    public void testAbbreviationsAreUniqueWithinEachLevelInBothLanguages() {
        final List<String> clashes = new ArrayList<>();
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            final Map<String, List<String>> idsByAbbreviation = new LinkedHashMap<>();
            for (Metric metric : CatalogTestSupport.builtInMetrics()) {
                final String key = StauLocale.withOverride(locale,
                        () -> metric.getLevel().exportName() + "/" + metric.getAbbreviation());
                idsByAbbreviation.computeIfAbsent(key, k -> new ArrayList<>()).add(metric.getId());
            }
            idsByAbbreviation.forEach((key, ids) -> {
                if (ids.size() > 1) {
                    clashes.add(locale + " " + key + ": " + String.join(", ", ids));
                }
            });
        }
        assertEquals(List.of(), clashes);
    }
}
