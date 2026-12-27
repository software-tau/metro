package stau.metro.ui;

import com.intellij.openapi.help.WebHelpProvider;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.StauLocale;

import java.util.Locale;
import java.util.Map;

/// The user help of the plugin on the web, in the language of the plugin. The help buttons of the dialogs and of the
/// settings pages open the page of their help topic, one of the constants of this class; the platform asks this
/// provider, registered in `plugin.xml`, for the topics that start with the id of the plugin.
///
/// Every page the plugin opens is here. A page that moves in the help site needs a redirect from its old address,
/// which the versions already installed keep opening.
public final class UserHelp extends WebHelpProvider {

    /// The topic of the Calculate Metrics dialog.
    public static final @NonNls String CALCULATE = "stau.metro.calculate";
    /// The topic of the Metrics Profiles dialog.
    public static final @NonNls String PROFILES = "stau.metro.profiles";
    /// The topic of the dialog of the thresholds of a profile.
    public static final @NonNls String THRESHOLDS = "stau.metro.thresholds";
    /// The topic of the dialog that exports the results.
    public static final @NonNls String EXPORT = "stau.metro.export";
    /// The topic of the settings pages.
    public static final @NonNls String SETTINGS = "stau.metro.settings";

    /// The topic of the dialog that sets up continuous integration.
    public static final @NonNls String CONTINUOUS_INTEGRATION = "stau.metro.continuous-integration";
    /// The topic of the files of `.idea` that the team shares, and of how to make Git see them.
    public static final @NonNls String SHARED_FILES = "stau.metro.shared-files";
    /// The topic of what each version changes.
    public static final @NonNls String RELEASE_NOTES = "stau.metro.release-notes";

    private static final @NonNls String SITE = "https://metro.stau.me/";
    // by topic, under the directory of the language
    private static final @NonNls Map<String, String> PAGES = Map.of(
            CALCULATE, "guide/calculating-metrics/",
            PROFILES, "configure/profiles/",
            THRESHOLDS, "configure/thresholds/",
            EXPORT, "guide/exporting/",
            SETTINGS, "configure/settings/",
            CONTINUOUS_INTEGRATION, "guide/continuous-integration/",
            SHARED_FILES, "configure/settings/",
            RELEASE_NOTES, "reference/release-notes/");
    // The section of the page of SHARED_FILES by language: its address comes from its title
    private static final @NonNls Map<Locale, String> SHARED_FILES_SECTION = Map.of(
            Locale.ENGLISH, "#the-files-that-the-team-shares",
            StauLocale.SPANISH, "#los-ficheros-que-comparte-el-equipo");

    /// The page of the topic; the front page for a topic of the plugin that has none.
    @Override
    public @NotNull @NonNls String getHelpPageUrl(@NotNull String topic) {
        final String page = frontPage() + PAGES.getOrDefault(topic, "");
        return SHARED_FILES.equals(topic) ? page + SHARED_FILES_SECTION.getOrDefault(StauLocale.current(), "") : page;
    }

    /// The address of the front page of the help.
    public static @NotNull @NonNls String frontPage() {
        return SITE + StauLocale.current().getLanguage() + "/";
    }
}
