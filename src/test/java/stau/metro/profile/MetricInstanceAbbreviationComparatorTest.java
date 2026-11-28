package stau.metro.profile;

import junit.framework.TestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;

import java.util.Locale;

public class MetricInstanceAbbreviationComparatorTest extends TestCase {

    // D-03: the order does not depend on the default locale (in Turkish "i" is upper-cased to a dotted "I")
    public void testOrderIgnoresTheDefaultLocale() {
        final Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            final MetricInstance ib = new MetricInstance(new NamedMetric("ib"));
            final MetricInstance ic = new MetricInstance(new NamedMetric("Ic"));

            assertTrue(new MetricInstanceAbbreviationComparator().compare(ib, ic) < 0);
        } finally {
            Locale.setDefault(original);
        }
    }

    private record NamedMetric(String abbreviation) implements Metric {

        @Override
        public @NotNull String getId() {
            return "method." + abbreviation.toLowerCase(Locale.ROOT);
        }

        @Override
        public @NotNull String getDisplayName() {
            return abbreviation;
        }

        @Override
        public @NotNull String getAbbreviation() {
            return abbreviation;
        }

        @Override
        public @NotNull MetricLevel getLevel() {
            return MetricLevel.METHOD;
        }

        @Override
        public @NotNull Aggregation getAggregation() {
            return Aggregation.SUM;
        }

        @Override
        public boolean isRecursive() {
            return false;
        }

        @Override
        public @NotNull MetricComputation createComputation() {
            throw new UnsupportedOperationException();
        }
    }
}
