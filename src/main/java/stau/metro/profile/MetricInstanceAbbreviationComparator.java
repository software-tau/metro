package stau.metro.profile;

import java.util.Comparator;

/// Orders metric instances by the abbreviation of their metric, ignoring case and independent of the default locale.
public class MetricInstanceAbbreviationComparator implements Comparator<MetricInstance> {

    @Override
    public int compare(MetricInstance o1, MetricInstance o2) {
        return String.CASE_INSENSITIVE_ORDER.compare(o1.getMetric().getAbbreviation(),
                o2.getMetric().getAbbreviation());
    }
}
