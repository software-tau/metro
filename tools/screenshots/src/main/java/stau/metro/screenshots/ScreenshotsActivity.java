package stau.metro.screenshots;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.PluginLanguage;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/// Starts a [ScreenshotSession] on the project the IDE opens, when the IDE was started by `./gradlew runIdeScreenshots`,
/// which sets `stau.metro.screenshots.out` (where the images go), `stau.metro.screenshots.only` (the names of the
/// shots to take, comma separated; empty for all of them), `stau.metro.screenshots.language` (that of the plugin in
/// the shots, `en` or `es`; English if it is not set) and `stau.metro.screenshots.theme` (that of the IDE, `light` or
/// `dark`; light if it is not set).
public final class ScreenshotsActivity implements ProjectActivity {

    static final String OUT_PROPERTY = "stau.metro.screenshots.out";
    static final String ONLY_PROPERTY = "stau.metro.screenshots.only";
    static final String LANGUAGE_PROPERTY = "stau.metro.screenshots.language";
    static final String THEME_PROPERTY = "stau.metro.screenshots.theme";

    @Override
    public Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        final String out = System.getProperty(OUT_PROPERTY);
        if (out != null && !out.isBlank()) {
            final Set<String> only = Arrays.stream(System.getProperty(ONLY_PROPERTY, "").split(","))
                    .map(String::trim).filter(name -> !name.isEmpty()).collect(Collectors.toSet());
            final PluginLanguage language = PluginLanguage.valueOf(
                    System.getProperty(LANGUAGE_PROPERTY, PluginLanguage.EN.name()).toUpperCase(Locale.ROOT));
            final boolean dark = "dark".equals(System.getProperty(THEME_PROPERTY));
            ApplicationManager.getApplication().invokeLater(
                    () -> new ScreenshotSession(project, Path.of(out), only, language, dark).start());
        }
        return Unit.INSTANCE;
    }
}
