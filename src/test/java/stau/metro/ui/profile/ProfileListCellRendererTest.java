package stau.metro.ui.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.JBList;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.io.IOException;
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
        assertFalse(text, text.contains("(built-in)"));
    }

    // The closed combo box of a narrow dialog cut the name, which was at the end
    public void testWithoutRoomForTheQuestionTheClosedComboBoxHasOnlyTheName() {
        final MetricsProfile complexity = new MetricsProfile("complexity", List.of());
        complexity.setPrebuiltId("complexity");
        final ProfileListCellRenderer renderer = new ProfileListCellRenderer(false);
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            renderer.getListCellRendererComponent(new JBList<>(), complexity, -1, false, false);
            assertEquals("Complexity metrics", renderer.getCharSequence(false).toString());
            renderer.getListCellRendererComponent(new JBList<>(), complexity, 0, false, false);
            assertEquals("Which code is hardest to understand and test?  Complexity metrics",
                    renderer.getCharSequence(false).toString());
            return null;
        });
    }

    public void testUserProfileShowsItsName() {
        final String text = StauLocale.withOverride(Locale.ENGLISH,
                () -> render(new MetricsProfile("mine", List.of())));
        assertEquals("mine  (IDE)", text);
    }

    // An IDE profile and a project profile of the same name are told apart, in English and in Spanish
    public void testProjectProfileShowsItsNameAndOrigin() throws IOException {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile original = repository.getSelectedProfile();
        final MetricsProfile shared = repository.createEmptyProfile("renderer test", getProject());
        try {
            assertEquals("renderer test  (project)", StauLocale.withOverride(Locale.ENGLISH, () -> render(shared)));
            assertEquals("renderer test  (proyecto)",
                    StauLocale.withOverride(StauLocale.SPANISH, () -> render(shared)));
            assertEquals("renderer test  (IDE)", StauLocale.withOverride(StauLocale.SPANISH,
                    () -> render(new MetricsProfile("renderer test", List.of()))));
        } finally {
            repository.deleteProfile(shared);
            repository.setSelectedProfile(original);
        }
    }
}
