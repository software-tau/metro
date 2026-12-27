package stau.metro.ci;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.MetroBundle;

/// The services that the plugin writes a job of continuous integration for.
public enum CiProvider {

    GITHUB("github.yml", "ci.provider.github"),
    GITLAB("gitlab.yml", "ci.provider.gitlab");

    private final String template;
    private final String nameKey;

    CiProvider(@NotNull @NonNls String template,
               @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String nameKey) {
        this.template = template;
        this.nameKey = nameKey;
    }

    /// The template of its job ([CiTemplate]).
    @NotNull @NonNls String template() {
        return template;
    }

    public @NotNull @Nls String displayName() {
        return MetroBundle.message(nameKey);
    }
}
