package stau.metro.ui.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfileRepository;

public class ProfileNameValidatorTest extends BasePlatformTestCase {

    private ProfileNameValidator validator() {
        return new ProfileNameValidator(MetricsProfileRepository.getInstance());
    }

    // G-13: a different message for each reason a name is refused
    public void testAnEmptyOrBlankNameHasItsOwnMessage() {
        assertEquals(MetroBundle.message("profile.name.empty"), validator().getErrorText(""));
        assertEquals(MetroBundle.message("profile.name.empty"), validator().getErrorText("   "));
    }

    public void testATrailingDotOrSpaceHasItsOwnMessage() {
        assertEquals(MetroBundle.message("profile.name.trailing"), validator().getErrorText("name."));
        assertEquals(MetroBundle.message("profile.name.trailing"), validator().getErrorText("name "));
    }

    public void testAReservedNameHasItsOwnMessage() {
        assertEquals(MetroBundle.message("profile.name.reserved"), validator().getErrorText("CON"));
        assertEquals(MetroBundle.message("profile.name.reserved"), validator().getErrorText("lpt1.txt"));
    }

    public void testAForbiddenCharacterKeepsTheListOfCharacters() {
        assertEquals(MetroBundle.message("profile.name.invalid"), validator().getErrorText("a*b"));
        assertEquals(MetroBundle.message("profile.name.invalid"), validator().getErrorText("a\tb"));
    }

    public void testTheMessagesDiffer() {
        assertFalse(MetroBundle.message("profile.name.empty").equals(MetroBundle.message("profile.name.invalid")));
        assertFalse(MetroBundle.message("profile.name.trailing").equals(MetroBundle.message("profile.name.reserved")));
        assertFalse(MetroBundle.message("profile.name.empty").equals(MetroBundle.message("profile.name.trailing")));
    }

    public void testAValidFreeNameHasNoError() {
        assertNull(validator().getErrorText("a free name"));
    }
}
