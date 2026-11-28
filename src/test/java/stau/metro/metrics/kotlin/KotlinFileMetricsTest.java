package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.testutil.MetricTestCase;

import java.util.List;

/**
 * The Kotlin metrics count Kotlin sources only: scripts (.kts, such as build.gradle.kts) are not counted.
 */
public class KotlinFileMetricsTest extends MetricTestCase {

    private List<PsiFile> files() {
        return List.of(
                myFixture.addFileToProject("p/K.kt", "package p\n\nfun f() = 1\n"),
                myFixture.addFileToProject("build.gradle.kts", "plugins {\n}\n"),
                myFixture.addFileToProject("A.java", "class A {\n}\n"));
    }

    public void testProjectMetricsIgnoreScripts() {
        final List<PsiFile> files = files();
        assertEquals(1.0, calculate(KotlinMetrics.NUM_KOTLIN_FILES_PROJECT, files).get("project"));
        assertEquals(2.0, calculate(KotlinMetrics.LINES_OF_KOTLIN_PROJECT, files).get("project"));
    }

    public void testModuleMetricsIgnoreScripts() {
        final List<PsiFile> files = files();
        final String module = getModule().getName();
        assertEquals(1.0, calculate(KotlinMetrics.NUM_KOTLIN_FILES_MODULE, files).get(module));
        assertEquals(2.0, calculate(KotlinMetrics.LINES_OF_KOTLIN_MODULE, files).get(module));
    }
}
