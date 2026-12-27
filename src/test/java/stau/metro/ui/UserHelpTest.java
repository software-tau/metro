package stau.metro.ui;

import com.intellij.help.impl.HelpManagerImpl;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.testutil.Languages;

import java.util.Map;

/// The help buttons of the plugin open its own help, in the language of the plugin and not in that of the IDE.
public class UserHelpTest extends BasePlatformTestCase {

    private static final Map<String, String> PAGES = Map.of(
            UserHelp.CALCULATE, "guide/calculating-metrics/",
            UserHelp.PROFILES, "configure/profiles/",
            UserHelp.THRESHOLDS, "configure/thresholds/",
            UserHelp.EXPORT, "guide/exporting/",
            UserHelp.SETTINGS, "configure/settings/",
            UserHelp.CONTINUOUS_INTEGRATION, "guide/continuous-integration/",
            UserHelp.RELEASE_NOTES, "reference/release-notes/");

    // Through the platform, which asks the provider registered in plugin.xml by the prefix of the topic
    public void testEachTopicOpensItsPageInTheLanguageOfThePlugin() {
        PAGES.forEach((topic, page) -> {
            assertEquals("https://metro.stau.me/en/" + page,
                    Languages.english(() -> HelpManagerImpl.getHelpUrl(topic)));
            assertEquals("https://metro.stau.me/es/" + page,
                    Languages.spanish(() -> HelpManagerImpl.getHelpUrl(topic)));
        });
    }

    // The address of a section comes from its title, which each language has in its own words
    public void testTheSharedFilesOpenTheirSectionOfThePageOfTheSettings() {
        assertEquals("https://metro.stau.me/en/configure/settings/#the-files-that-the-team-shares",
                Languages.english(() -> HelpManagerImpl.getHelpUrl(UserHelp.SHARED_FILES)));
        assertEquals("https://metro.stau.me/es/configure/settings/#los-ficheros-que-comparte-el-equipo",
                Languages.spanish(() -> HelpManagerImpl.getHelpUrl(UserHelp.SHARED_FILES)));
    }

    public void testATopicWithoutAPageOpensTheFrontPage() {
        assertEquals("https://metro.stau.me/en/",
                Languages.english(() -> HelpManagerImpl.getHelpUrl("stau.metro.unknown")));
        assertEquals("https://metro.stau.me/es/", Languages.spanish(UserHelp::frontPage));
    }
}
