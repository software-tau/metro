package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.analysis.api.projectStructure.KaModule;
import org.jetbrains.kotlin.analysis.api.projectStructure.ModuleProviderKt;
import org.jetbrains.kotlin.platform.jvm.JvmPlatformKt;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.settings.RunSettings;

/// Which Kotlin files a run measures, and which of them Java sees (see
/// `docs/plans/2026-12-04-kotlin-multiplatform.md`).
///
/// - A Kotlin source file of the JVM is always measured.
/// - A file of a module of another platform (common, JS, Wasm, native: the `commonMain`, `jsMain`, `iosMain`... source
///   sets of a multiplatform project) is measured when the settings ask for it
///   ([RunSettings#measureOtherKotlinPlatforms]).
/// - A script (`.kts`) is measured when the settings ask for scripts ([RunSettings#measureKotlinScripts]); a Gradle
///   script (`*.gradle.kts`) only when they also ask for the Gradle ones ([RunSettings#measuresGradleScripts]).
///
/// The settings are those the project of the file shares, or else those of the IDE ([RunSettings#effective]), read on
/// each call, as for generated code. Only a source file of the JVM has the classes that Java sees, the light classes
/// ([#hasJavaView]): the metrics computed on them leave the other files empty.
final class KotlinFiles {

    /// The end of the name of a Gradle script.
    private static final String GRADLE_SCRIPT = ".gradle.kts";

    private KotlinFiles() {
    }

    /// Whether a run measures the file: a Kotlin file of the JVM that is not a script, as always, or a script or a
    /// source file of another platform that the settings include. A compiled file of another platform is never one.
    static boolean isMeasured(@NotNull PsiFile file) {
        if (!(file instanceof KtFile ktFile)) {
            return false;
        }
        if (ktFile.isScript()) {
            return isMeasuredScript(ktFile);
        }
        return isJvm(ktFile)
                || !ktFile.isCompiled() && RunSettings.effective(ktFile.getProject()).measureOtherKotlinPlatforms();
    }

    /// Whether the settings measure the script: scripts are on, and so are Gradle scripts if it is one.
    static boolean isMeasuredScript(@NotNull KtFile script) {
        final RunSettings settings = RunSettings.effective(script.getProject());
        return isGradleScript(script) ? settings.measuresGradleScripts() : settings.measureKotlinScripts();
    }

    /// Whether the file is a Gradle script: its name ends with `.gradle.kts` (`build.gradle.kts`,
    /// `settings.gradle.kts`, `init.gradle.kts`, a precompiled script plugin).
    static boolean isGradleScript(@NotNull KtFile file) {
        return file.getName().endsWith(GRADLE_SCRIPT);
    }

    /// Whether Java sees the classes of the file: a Kotlin source file of the JVM that is not a script. The light
    /// classes of the platform exist only for those ([KtFile#getClasses] is empty for a script and for a file of
    /// another platform), so that the dependency graph, the inheritors, the calls that Java sees and the tests leave
    /// the other files out.
    static boolean hasJavaView(@NotNull PsiFile file) {
        return file instanceof KtFile ktFile && !ktFile.isScript() && isJvm(ktFile);
    }

    /// Whether the Analysis API puts the file in a module of the JVM platform: the target platform of its `KaModule`.
    static boolean isJvm(@NotNull KtFile file) {
        final KaModule module = ModuleProviderKt.kaModule(file, null);
        return JvmPlatformKt.isJvm(module.getTargetPlatform());
    }
}
