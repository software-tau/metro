package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.platform.CommonPlatforms;
import org.jetbrains.kotlin.platform.jvm.JvmPlatforms;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

/// Which Kotlin files the language support handles: scripts and the files of a module that is not of the JVM platform
/// are left out, since every platform of a multiplatform project has its own `actual class C` with the same key.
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
}
