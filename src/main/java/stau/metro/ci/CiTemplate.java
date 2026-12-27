package stau.metro.ci;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The text of a job of continuous integration with its variants, in a resource of this package. It is YAML with two
/// marks: the lines between `#if name` and `#end` are only for the jobs with that option, or without it if the name
/// follows a `!`, and `@NAME@` stands for a value.
///
/// The jobs are those of the README, section "Use in CI", which were tried in containers: `CiJobTest` fails when they
/// no longer say the same.
final class CiTemplate {

    private static final @NonNls String IF = "#if ";
    private static final @NonNls String END = "#end";
    private static final Pattern VALUE = Pattern.compile("@([A-Z_]+)@");

    private final String text;

    CiTemplate(@NotNull @NonNls String text) {
        this.text = text;
    }

    static @NotNull CiTemplate of(@NotNull CiProvider provider) {
        try (InputStream in = Objects.requireNonNull(CiTemplate.class.getResourceAsStream(provider.template()),
                provider.template())) {
            return new CiTemplate(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// The job with these options and values.
    ///
    /// @throws IllegalStateException if the template has a mark without its pair or asks for a value that is not given
    @NotNull @NonNls String fill(@NotNull Set<@NonNls String> options, @NotNull Map<@NonNls String, String> values) {
        final StringBuilder filled = new StringBuilder();
        // Whether each condition that is open holds, along with those around it
        final Deque<Boolean> conditions = new ArrayDeque<>();
        for (final String line : text.lines().toList()) {
            final boolean kept = conditions.isEmpty() || conditions.peek();
            if (line.startsWith(IF)) {
                final String condition = line.substring(IF.length());
                conditions.push(kept && (condition.startsWith("!") ? !options.contains(condition.substring(1))
                        : options.contains(condition)));
            } else if (line.equals(END)) {
                if (conditions.isEmpty()) {
                    throw new IllegalStateException(END + " without " + IF);
                }
                conditions.pop();
            } else if (kept) {
                filled.append(valuesIn(line, values)).append('\n');
            }
        }
        if (!conditions.isEmpty()) {
            throw new IllegalStateException(IF + " without " + END);
        }
        return filled.toString();
    }

    private static String valuesIn(String line, Map<String, String> values) {
        return VALUE.matcher(line).replaceAll(match -> {
            final String value = values.get(match.group(1));
            if (value == null) {
                throw new IllegalStateException("No value for " + match.group());
            }
            return Matcher.quoteReplacement(value);
        });
    }
}
