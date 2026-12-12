package stau.metro.settings;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// The options of **Settings | Tools | Stau Metro** that decide which files a run measures: generated code, Kotlin
/// scripts, Gradle scripts and the Kotlin of other platforms. A project may share its own in
/// `.idea/stau-metro-run.xml` ([ProjectRunSettings]), which then go before those of the IDE ([StauMetroConfig]), in
/// the IDE as in the CI command (see `docs/plans/2026-12-12-project-run-settings.md`).
///
/// Every reader of these options asks [#effective], so that a run, the editor and the CI command agree.
///
/// @param includeGeneratedCode        whether generated code is measured ([StauMetroConfig#includeGeneratedCode])
/// @param measureKotlinScripts        whether the Kotlin scripts (`.kts`) are measured, but for the Gradle ones
/// @param measureGradleScripts        whether, with the scripts, the Gradle scripts (`*.gradle.kts`) are measured too:
///                                    the option as saved, see [#measuresGradleScripts]
/// @param measureOtherKotlinPlatforms whether the Kotlin of the modules of platforms other than the JVM is measured
public record RunSettings(boolean includeGeneratedCode, boolean measureKotlinScripts, boolean measureGradleScripts,
                          boolean measureOtherKotlinPlatforms) {

    /// Every option off: the defaults of the IDE, and the value of an option that a project file leaves out.
    public static final RunSettings DEFAULT = new RunSettings(false, false, false, false);

    /// Whether a run measures the Gradle scripts: only with the scripts.
    public boolean measuresGradleScripts() {
        return measureKotlinScripts && measureGradleScripts;
    }

    /// The options as this IDE has them, for every project that does not share its own.
    public static @NotNull RunSettings ide() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        return new RunSettings(config.isIncludeGeneratedCode(), config.isMeasureKotlinScripts(),
                config.isMeasureGradleScripts(), config.isMeasureOtherKotlinPlatforms());
    }

    /// The options a run of the project uses: those the project shares ([ProjectRunSettings#sharedOf]), if it does,
    /// else those of the IDE ([#ide]). The four go together: a project file replaces all of them. Read on each call;
    /// from any thread.
    ///
    /// @param project the project of the run, the file or the scope; `null` for the options of the IDE
    public static @NotNull RunSettings effective(@Nullable Project project) {
        final RunSettings shared = ProjectRunSettings.sharedOf(project);
        return shared != null ? shared : ide();
    }
}
