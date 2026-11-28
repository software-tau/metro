package stau.metro.i18n;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.DefaultBundleService;

import java.util.Locale;

public class StauBundleLocaleTest extends BasePlatformTestCase {

    private static final class TestBundle extends StauBundle {
        TestBundle() {
            super(TestBundle.class, "messages.StauTestBundle");
        }
    }

    private Locale jvmDefault;
    private TestBundle bundle;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        jvmDefault = Locale.getDefault();
        Locale.setDefault(StauLocale.SPANISH);
        bundle = new TestBundle();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            Locale.setDefault(jvmDefault);
        } finally {
            super.tearDown();
        }
    }

    public void testEnglishIgnoresSpanishJvmDefault() {
        assertEquals("Hello", StauLocale.withOverride(Locale.ENGLISH, () -> bundle.getMessage("greeting")));
    }

    public void testSpanish() {
        assertEquals("Hola", StauLocale.withOverride(StauLocale.SPANISH, () -> bundle.getMessage("greeting")));
    }

    public void testMissingSpanishKeyFallsBackToEnglish() {
        assertEquals("Only in English",
                StauLocale.withOverride(StauLocale.SPANISH, () -> bundle.getMessage("only.english")));
    }

    public void testSwitchingLanguageTakesEffectOnTheSameBundle() {
        assertEquals("Hello", StauLocale.withOverride(Locale.ENGLISH, () -> bundle.getMessage("greeting")));
        assertEquals("Hola", StauLocale.withOverride(StauLocale.SPANISH, () -> bundle.getMessage("greeting")));
        assertEquals("Hello", StauLocale.withOverride(Locale.ENGLISH, () -> bundle.getMessage("greeting")));
    }

    public void testSwitchingLanguageTakesEffectInDefaultBundleMode() {
        DefaultBundleService.getInstance().compute(() -> {
            assertEquals("Hello", StauLocale.withOverride(Locale.ENGLISH, () -> bundle.getMessage("greeting")));
            assertEquals("Hola", StauLocale.withOverride(StauLocale.SPANISH, () -> bundle.getMessage("greeting")));
            return null;
        });
    }

    public void testAutoFollowsSupportedIdeLanguage() {
        assertEquals(StauLocale.SPANISH, StauLocale.resolve(PluginLanguage.AUTO, Locale.of("es", "ES")));
        assertEquals(Locale.ENGLISH, StauLocale.resolve(PluginLanguage.AUTO, Locale.ENGLISH));
        assertEquals(Locale.ENGLISH, StauLocale.resolve(PluginLanguage.AUTO, Locale.GERMAN));
    }

    public void testExplicitLanguageIgnoresIdeLanguage() {
        assertEquals(Locale.ENGLISH, StauLocale.resolve(PluginLanguage.EN, StauLocale.SPANISH));
        assertEquals(StauLocale.SPANISH, StauLocale.resolve(PluginLanguage.ES, Locale.ENGLISH));
    }
}
