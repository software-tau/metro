package stau.metro.core;

import java.util.Comparator;

/// Orders metrics by their abbreviation, ignoring case and independent of the default locale.
public class MetricAbbreviationComparator implements Comparator<Metric> {

    @Override
    public int compare(Metric metric1, Metric metric2) {
        return String.CASE_INSENSITIVE_ORDER.compare(metric1.getAbbreviation(), metric2.getAbbreviation());
    }
}
