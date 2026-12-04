package stau.metro.ui.profile;

import stau.metro.core.Metric;
import stau.metro.help.MetricHelpRenderer;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/// The filter of the metrics tree: every word typed must appear in the name, the abbreviation or the help of the
/// metric, ignoring case and accents. Words in quotes are one.
public final class MetricFilter {

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

    private MetricFilter() {
    }

    public static Predicate<Metric> matching(final String filter) {
        final List<String> tokens = tokenize(filter);
        return metric -> accepts(metric, tokens);
    }

    /// Whether the name or the abbreviation of the metric has every one of the words of the filter, ignoring case
    /// and accents: for the lists that filter by name only, not by help text.
    public static boolean acceptsName(final Metric metric, final List<String> tokens) {
        final String text = normalizeForSearch(metric.getDisplayName() + " " + metric.getAbbreviation());
        for (String token : tokens) {
            if (!text.contains(normalizeForSearch(token))) {
                return false;
            }
        }
        return true;
    }

    static boolean accepts(final Metric metric, final List<String> tokens) {
        if (tokens.isEmpty()) {
            return true;
        }
        final String text = normalizeForSearch(String.join(" ", metric.getDisplayName(), metric.getAbbreviation(),
                MetricHelpRenderer.searchableText(metric)));
        for (String token : tokens) {
            if (!text.contains(normalizeForSearch(token))) {
                return false;
            }
        }
        return true;
    }

    static String normalizeForSearch(final String text) {
        return DIACRITICS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT);
    }

    /// Splits the filter at white space; a part in single or double quotes keeps its spaces and loses the quotes
    /// (one left open runs to the end).
    public static List<String> tokenize(final CharSequence filter) {
        final List<String> tokens = new ArrayList<>();
        final StringBuilder token = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < filter.length(); i++) {
            final char c = filter.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    token.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (Character.isWhitespace(c)) {
                flush(tokens, token);
            } else {
                token.append(c);
            }
        }
        flush(tokens, token);
        return tokens;
    }

    private static void flush(final List<String> tokens, final StringBuilder token) {
        if (!token.isEmpty()) {
            tokens.add(token.toString());
            token.setLength(0);
        }
    }
}
