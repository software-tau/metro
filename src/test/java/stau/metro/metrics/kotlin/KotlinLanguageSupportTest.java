package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.LocalSearchScope;
import org.jetbrains.kotlin.platform.CommonPlatforms;
import org.jetbrains.kotlin.platform.jvm.JvmPlatforms;
import org.jetbrains.kotlin.platform.konan.NativePlatforms;
import org.jetbrains.kotlin.platform.wasm.WasmPlatforms;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

import java.util.Set;

/// Which Kotlin files the language support handles: by default, the source files of the JVM; the scripts, the Gradle
/// ones apart, and the files of a module of another platform only when the settings measure them
/// ([KotlinFiles#isMeasured]). Only the files of the JVM that are not scripts have the classes that Java sees
/// ([KotlinFiles#hasJavaView]).
public class KotlinLanguageSupportTest extends MetricTestCase {

    private final KotlinLanguageSupport support = new KotlinLanguageSupport();

    public void testFileOfTheJvmIsHandled() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        assertTrue(support.handles(file));
    }

    public void testFileOfAModuleDeclaredJvmIsHandled() {
        KotlinPlatforms.declare(getModule(), JvmPlatforms.INSTANCE.getDefaultJvmPlatform());
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        assertTrue(support.handles(file));
    }

    public void testFileOfACommonModuleIsNotHandled() {
        KotlinPlatforms.declare(getModule(), CommonPlatforms.INSTANCE.getDefaultCommonPlatform());
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        assertTrue(file instanceof KtFile);
        assertFalse(support.handles(file));
    }

    public void testFileOfAJsModuleIsNotHandled() {
        KotlinPlatforms.declareJs(getModule());
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        assertFalse(support.handles(file));
    }

    // The platform is read when asked: a module that turns to another platform takes its files with it
    public void testFileFollowsTheModuleWhenItsPlatformChanges() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        assertTrue(support.handles(file));
        KotlinPlatforms.declareJs(getModule());
        assertFalse(support.handles(file));
    }

    public void testScriptIsNotHandled() {
        final PsiFile file = myFixture.addFileToProject("build.gradle.kts", "plugins {\n}\n");
        assertFalse(support.handles(file));
    }

    public void testJavaFileIsNotHandled() {
        final PsiFile file = myFixture.addFileToProject("A.java", "class A {\n}\n");
        assertFalse(support.handles(file));
    }

    // ---- the options of the settings ----

    private void measure(boolean scripts, boolean gradleScripts, boolean otherPlatforms) {
        KotlinFixtures.measure(getTestRootDisposable(), scripts, gradleScripts, otherPlatforms);
    }

    public void testScriptIsHandledWhenTheSettingsMeasureScripts() {
        final PsiFile script = myFixture.addFileToProject("scripts/tool.kts", "fun f() = 1\n");
        final PsiFile mainKts = myFixture.addFileToProject("scripts/report.main.kts", "println(1)\n");
        final PsiFile gradle = myFixture.addFileToProject("build.gradle.kts", "plugins {\n}\n");
        assertFalse(support.handles(script));
        measure(true, false, false);
        assertTrue(support.handles(script));
        assertTrue(support.handles(mainKts));
        assertFalse(support.handles(gradle));
        measure(true, true, false);
        assertTrue(support.handles(script));
        assertTrue(support.handles(gradle));
    }

    public void testGradleScriptsNeedTheScripts() {
        final PsiFile script = myFixture.addFileToProject("scripts/tool.kts", "fun f() = 1\n");
        final PsiFile gradle = myFixture.addFileToProject("settings.gradle.kts", "rootProject.name = \"x\"\n");
        measure(false, true, false);
        assertFalse(support.handles(script));
        assertFalse(support.handles(gradle));
    }

    // Measuring the scripts takes nothing of other platforms, and the other way round
    public void testTheOptionsAreIndependent() {
        final PsiFile script = myFixture.addFileToProject("scripts/tool.kts", "fun f() = 1\n");
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        KotlinPlatforms.declare(getModule(), CommonPlatforms.INSTANCE.getDefaultCommonPlatform());
        measure(true, true, false);
        assertTrue(support.handles(script));
        assertFalse(support.handles(file));
        measure(false, false, true);
        assertFalse(support.handles(script));
        assertTrue(support.handles(file));
    }

    public void testFileOfACommonModuleIsHandledWhenTheSettingsMeasureOtherPlatforms() {
        KotlinPlatforms.declare(getModule(), CommonPlatforms.INSTANCE.getDefaultCommonPlatform());
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nexpect fun f(): Int\n");
        measure(false, false, true);
        assertTrue(support.handles(file));
        assertFalse(support.hasJavaView(file));
    }

    public void testFilesOfTheJsWasmAndNativePlatformsAreHandledWhenTheSettingsMeasureOtherPlatforms() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        measure(false, false, true);
        KotlinPlatforms.declareJs(getModule());
        assertTrue(support.handles(file));
        assertFalse(support.hasJavaView(file));
        KotlinPlatforms.declare(getModule(), WasmPlatforms.INSTANCE.getWasmJs());
        assertTrue(support.handles(file));
        assertFalse(support.hasJavaView(file));
        KotlinPlatforms.declare(getModule(), NativePlatforms.INSTANCE.getUnspecifiedNativePlatform());
        assertTrue(support.handles(file));
        assertFalse(support.hasJavaView(file));
    }

    public void testOnlyTheFilesOfTheJvmHaveTheJavaView() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        final PsiFile script = myFixture.addFileToProject("scripts/tool.kts", "fun f() = 1\n");
        measure(true, true, true);
        assertTrue(support.hasJavaView(file));
        assertFalse(support.hasJavaView(script));
    }

    // A script without a script configuration is a file that the IDE does not analyse, and the support lists it
    public void testTheMeasuredScriptsAreListedForTheTraversal() {
        final PsiFile script = myFixture.addFileToProject("scripts/tool.kts", "fun f() = 1\n");
        final PsiFile gradle = myFixture.addFileToProject("build.gradle.kts", "plugins {\n}\n");
        final PsiFile file = myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n");
        final GlobalSearchScope project = GlobalSearchScope.projectScope(getProject());
        assertEmpty(support.unanalysedFiles(getProject(), project));
        assertFalse(support.measuresUnanalysed(script));

        measure(true, false, false);
        assertEquals(Set.of(script.getVirtualFile(), gradle.getVirtualFile()),
                Set.copyOf(support.unanalysedFiles(getProject(), project)));
        assertTrue(support.measuresUnanalysed(script));
        assertFalse(support.measuresUnanalysed(gradle));
        assertFalse(support.measuresUnanalysed(file));
        assertEquals(Set.of(script.getVirtualFile()),
                Set.copyOf(support.unanalysedFiles(getProject(), new LocalSearchScope(new PsiFile[]{script, file}))));

        measure(true, true, false);
        assertTrue(support.measuresUnanalysed(gradle));
    }

    public void testTheMetricsThatNeedTheJavaViewHaveAHelpNote() {
        assertNotNull(support.helpNote(ClassMetrics.COUPLING_BETWEEN_OBJECTS));
        assertNotNull(support.helpNote(ClassMetrics.DEPTH_OF_INHERITANCE));
        assertNotNull(support.helpNote(MethodMetrics.NUM_TIMES_CALLED));
        assertNotNull(support.helpNote(PackageMetrics.NUM_TEST_CASES));
        assertNotNull(support.helpNote(PackageMetrics.INSTABILITY));
        assertNotNull(support.helpNote(ProjectMetrics.POLYMORPHISM_FACTOR));
        assertNull(support.helpNote(MethodMetrics.LINES_OF_CODE));
        assertNull(support.helpNote(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY));
        assertNull(support.helpNote(PackageMetrics.NUM_CLASSES));
    }
}
