package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.DecimalFormatSymbols;
import java.util.Base64;

/// The style and the script of the HTML report, which are files of the plugin written inside every report, and the texts
/// that the script shows.
@NonNls
final class HtmlResources {

    private static final String STYLE = "/report/report.css";
    private static final String SCRIPT = "/report/report.js";

    private HtmlResources() {
    }

    static @NotNull String style() throws IOException {
        return read(STYLE);
    }

    static @NotNull String script() throws IOException {
        return read(SCRIPT);
    }

    // With the line ends that a browser reads, whatever the checkout has: the hash of the script is of that text
    private static String read(final String path) throws IOException {
        try (InputStream in = HtmlResources.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new FileNotFoundException(path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    /// The policy of the report: no request to the network, and no script but its own, told by its hash. Neither an
    /// attribute nor a script that a name could bring in would run.
    static @NotNull String contentSecurityPolicy(final @NotNull String script) {
        return "default-src 'none'; style-src 'unsafe-inline'; script-src 'sha256-" + sha256(script)
                + "'; base-uri 'none'; form-action 'none'";
    }

    private static String sha256(final String text) {
        try {
            return Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // every Java platform has it
        }
    }

    /// The texts of the script and the marks of its numbers, in the language of the plugin, as a JSON object that can be
    /// written inside a `script` element.
    static @NotNull String texts() {
        final DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(StauLocale.current());
        final StringWriter text = new StringWriter();
        final JsonWriter json = new JsonWriter(new PrintWriter(text));
        json.beginObject(true);
        json.name("decimal").value(String.valueOf(symbols.getDecimalSeparator()));
        json.name("group").value(String.valueOf(symbols.getGroupingSeparator()));
        json.name("filter").value(MetroBundle.message("ui.filter.placeholder"));
        json.name("show").value(MetroBundle.message("html.filter.show"));
        json.name("all").value(MetroBundle.message("html.filter.all"));
        json.name("hot").value(MetroBundle.message("html.filter.hot-spots"));
        json.name("error").value(MetroBundle.message("html.filter.errors"));
        json.name("warning").value(MetroBundle.message("html.filter.warnings"));
        json.name("reset").value(MetroBundle.message("ui.rows.show-all"));
        json.name("rows").value(MetroBundle.message("ui.rows.count", "{0}", "{1}"));
        json.name("none").value(MetroBundle.message("html.filter.none"));
        json.name("totals").value(MetroBundle.message("ui.rows.hidden.totals"));
        json.name("loaded").value(MetroBundle.message("html.rows.loaded", "{0}", "{1}"));
        json.name("loadAll").value(MetroBundle.message("html.rows.load-all"));
        json.endObject();
        return escapeInScript(text.toString().trim());
    }

    /// Escapes JSON for the content of a `script` element, where the parser of HTML looks for `</script` and `<!--` and
    /// knows no entities: JSON has `<`, `>` and `&` only inside its strings, where they can be written as `\\u003c`.
    static @NotNull String escapeInScript(final @NotNull String json) {
        return json.replace("&", "\\u0026").replace("<", "\\u003c").replace(">", "\\u003e");
    }
}
