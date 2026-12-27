package stau.metro.settings;

import com.intellij.openapi.project.Project;
import com.intellij.util.PathUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

    /// One of the options, as the runs and their snapshots say which ones they were measured with.
    public enum Option {
        GENERATED_CODE(ProjectRunSettings.INCLUDE_GENERATED_CODE, RunSettings::includeGeneratedCode),
        KOTLIN_SCRIPTS(ProjectRunSettings.MEASURE_KOTLIN_SCRIPTS, RunSettings::measureKotlinScripts),
        GRADLE_SCRIPTS(ProjectRunSettings.MEASURE_GRADLE_SCRIPTS, RunSettings::measuresGradleScripts),
        OTHER_KOTLIN_PLATFORMS(ProjectRunSettings.MEASURE_OTHER_KOTLIN_PLATFORMS,
                RunSettings::measureOtherKotlinPlatforms);

        private final @NonNls String id;
        private final Predicate<RunSettings> measured;

        Option(@NonNls String id, Predicate<RunSettings> measured) {
            this.id = id;
            this.measured = measured;
        }

        /// The name of the option in the files of the plugin, which does not change.
        public @NotNull @NonNls String id() {
            return id;
        }
    }

    /// Every option off: the defaults of the IDE, and the value of an option that a project file leaves out.
    public static final RunSettings DEFAULT = new RunSettings(false, false, false, false);

    /// The extensions of the files that a run may measure.
    static final @NonNls List<String> EXTENSIONS = List.of("java", "kt", "kts");
    private static final @NonNls String SCRIPT = ".kts";
    private static final @NonNls String GRADLE_SCRIPT = ".gradle.kts";

    /// Whether a run may measure a file of this name: a Java or a Kotlin one, and a script only with its option. The
    /// name does not tell the platform of the Kotlin of a module, nor generated code.
    public boolean measures(@NotNull String fileName) {
        if (isScript(fileName)) {
            return fileName.endsWith(GRADLE_SCRIPT) ? measuresGradleScripts() : measureKotlinScripts;
        }
        return EXTENSIONS.contains(PathUtil.getFileExtension(fileName));
    }

    static boolean isScript(@NotNull String fileName) {
        return fileName.endsWith(SCRIPT);
    }

    /// Whether a run measures the Gradle scripts: only with the scripts.
    public boolean measuresGradleScripts() {
        return measureKotlinScripts && measureGradleScripts;
    }

    /// The options that are on, as a run applies them: that of the Gradle scripts only with that of the scripts.
    public @NotNull Set<Option> measured() {
        return Stream.of(Option.values()).filter(option -> option.measured.test(this))
                .collect(Collectors.toUnmodifiableSet());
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
