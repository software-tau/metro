package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.DeclarativeInlayHintsSettings;
import com.intellij.codeInsight.hints.declarative.InlayHintsProviderExtensionBean;
import com.intellij.codeInsight.hints.settings.InlaySettingsConfigurable;
import com.intellij.codeInsight.hints.settings.InlaySettingsConfigurableKt;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ex.ConfigurableWrapper;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

/// The settings of the hints, for who has to tell the user about them: the page of the IDE has them once for Java and
/// once for Kotlin, and here they are those of Java, which is always there.
public final class HintSettings {

    private static final @NonNls String PROVIDER = "stau.metro.java";

    private HintSettings() {
    }

    /// Whether the editor leaves out the hints of what is far from its thresholds
    /// ([HintOption#SKIP_FAR_FROM_THRESHOLDS]). Not with the hints off, nor with only the values beyond a threshold,
    /// which is a choice of the user that leaves out more. From any thread.
    public static boolean leaveOutWhatIsFar() {
        return ReadAction.computeBlocking(() -> {
            final DeclarativeInlayHintsSettings settings = DeclarativeInlayHintsSettings.Companion.getInstance();
            return !Boolean.FALSE.equals(settings.isProviderEnabled(PROVIDER))
                    && isOn(settings, HintOption.SKIP_FAR_FROM_THRESHOLDS)
                    && !isOn(settings, HintOption.ONLY_BEYOND_THRESHOLDS);
        });
    }

    private static boolean isOn(DeclarativeInlayHintsSettings settings, HintOption option) {
        final Boolean chosen = settings.isOptionEnabled(option.id(), PROVIDER);
        return chosen == null ? option.isEnabledByDefault() : chosen;
    }

    /// The name of the option that leaves them out as the settings show it, which is in the language of the IDE and not
    /// in the one of the plugin.
    public static @NotNull @Nls String nameOfLeavingOut() {
        final InlayHintsProviderExtensionBean provider = InlayHintsProviderExtensionBean.Companion.getEP()
                .getExtensionList().stream().filter(each -> PROVIDER.equals(each.getProviderId())).findFirst()
                .orElseThrow();
        return provider.getOptions().stream()
                .filter(each -> HintOption.SKIP_FAR_FROM_THRESHOLDS.id().equals(each.getOptionId())).findFirst()
                .orElseThrow().getName(provider);
    }

    /// Opens the settings of the IDE on the hints. From the EDT.
    public static void show(@NotNull Project project) {
        InlaySettingsConfigurableKt.showInlaySettings(project, JavaLanguage.INSTANCE,
                each -> PROVIDER.equals(each.getId()));
    }

    /// Selects the hints in that page, which opens with its tree closed and has them three levels down. From the EDT,
    /// once the page is shown.
    public static void selectIn(@NotNull Configurable page) {
        final InlaySettingsConfigurable hints = ConfigurableWrapper.cast(InlaySettingsConfigurable.class, page);
        if (hints != null) {
            hints.selectModel(JavaLanguage.INSTANCE, each -> PROVIDER.equals(each.getId()));
        }
    }
}
