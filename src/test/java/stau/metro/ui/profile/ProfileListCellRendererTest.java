package stau.metro.ui.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.JBList;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;

import java.util.List;
import java.util.Locale;

public class ProfileListCellRendererTest extends BasePlatformTestCase {

    private static String render(MetricsProfile profile) {
        final ProfileListCellRenderer renderer = new ProfileListCellRenderer();
        renderer.getListCellRendererComponent(new JBList<>(), profile, -1, false, false);
        return renderer.getCharSequence(false).toString();
    }

    public void testPrebuiltProfileShowsQuestionThenName() {
        final MetricsProfile complexity = new MetricsProfile("complexity", List.of());
        complexity.setPrebuiltId("complexity");
        final String text = StauLocale.withOverride(Locale.ENGLISH, () -> render(complexity));
        assertTrue(text, text.startsWith("Which code is hardest to understand and test?"));
        assertTrue(text, text.contains("Complexity metrics"));
        assertFalse(text, text.contains("(system)"));
    }

    public void testUserProfileShowsItsName() {
        final String text = StauLocale.withOverride(Locale.ENGLISH,
                () -> render(new MetricsProfile("mine", List.of())));
        assertEquals("mine  (user)", text);
    }
}
