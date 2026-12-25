package stau.metro.ui.profile;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.InputValidatorEx;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProfileNames;

/**
 * Accepts a new profile name only when it can be used as a file name and no profile of the same origin has it yet: an
 * IDE profile, or a project profile of the given project.
 */
public class ProfileNameValidator implements InputValidatorEx {

    private final MetricsProfileRepository repository;
    private final @Nullable Project inProject;

    public ProfileNameValidator(MetricsProfileRepository repository) {
        this(repository, null);
    }

    /** @param inProject the project the profile goes to, or {@code null} for an IDE profile */
    ProfileNameValidator(MetricsProfileRepository repository, @Nullable Project inProject) {
        this.repository = repository;
        this.inProject = inProject;
    }

    @Override
    public @Nullable String getErrorText(String inputString) {
        if (!ProfileNames.isValid(inputString)) {
            return MetroBundle.message(invalidNameKey(inputString));
        }
        if (repository.profileExists(inputString, inProject)) {
            return MetroBundle.message("ui.profile.create-failed-duplicate", inputString);
        }
        return null;
    }

    // Which rule of ProfileNames the name breaks: a reserved device name is valid once it has a prefix, a forbidden
    // character is not
    private static String invalidNameKey(String name) {
        if (name.isBlank()) {
            return "profile.name.empty";
        }
        if (name.endsWith(".") || name.endsWith(" ")) {
            return "profile.name.trailing";
        }
        return ProfileNames.isValid("_" + name) ? "profile.name.reserved" : "profile.name.invalid";
    }

    @Override
    public boolean canClose(String inputString) {
        return checkInput(inputString);
    }
}
