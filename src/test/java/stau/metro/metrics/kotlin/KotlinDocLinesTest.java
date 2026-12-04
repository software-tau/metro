package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.idea.base.platforms.KotlinPlatformUtils;
import org.jetbrains.kotlin.platform.js.JsPlatforms;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The documentation lines of the Kotlin rows, twins of the Javadoc lines of Java: only the KDoc comments count.
public class KotlinDocLinesTest extends MetricTestCase {

    private static final String MODULE = "light_idea_test_case";

    private List<PsiFile> documentation() {
        return List.of(myFixture.addFileToProject("p/K.kt", KotlinCommentsTest.DOCUMENTATION));
    }

    public void testMethodDocLines() {
        assertEquals(Map.of("p.C.<init>(Int, Int, Int)", 1.0, "p.C.f()", 1.0, "p.C.y.get()", 0.0,
                        "p.C.constructor()", 0.0, "p.C.undocumented()", 0.0, "p.C.N.g()", 1.0, "p.D.<init>(Int, Int)", 0.0,
                        "p.E.paint()", 0.0, "p.I.m()", 0.0, "p.KKt.top()", 1.0),
                calculate(MethodMetrics.JAVADOC_LINES_OF_CODE, documentation()));
    }

    public void testClassDocLines() {
        assertEquals(Map.of("p.C", 5.0, "p.C.N", 1.0, "p.D", 4.0, "p.E", 2.0, "p.O", 0.0),
                calculate(ClassMetrics.JAVADOC_LINES_OF_CODE, documentation()));
    }

    public void testInterfaceDocLines() {
        assertEquals(Map.of("p.I", 1.0), calculate(InterfaceMetrics.JAVADOC_LINES_OF_CODE, documentation()));
    }

    public void testEveryLevelOfTheAggregates() {
        final List<PsiFile> files = documentation();
        assertEquals(Map.of("p", 14.0), calculate(PackageMetrics.JAVADOC_LINES_OF_CODE, files));
        assertEquals(Map.of("p", 14.0), calculate(PackageMetrics.JAVADOC_LINES_OF_CODE_RECURSIVE, files));
        assertEquals(14.0, calculate(ModuleMetrics.JAVADOC_LINES_OF_CODE, files).get(MODULE));
        assertEquals(14.0, calculate(ProjectMetrics.JAVADOC_LINES_OF_CODE, files).get("project"));
    }

    public void testTheTwinInJavaGivesTheSameValues() {
        final PsiFile kotlin = myFixture.addFileToProject("pk/C.kt", """
                package pk
                /** Doc of C.
                 * second */
                class C {
                    // line
                    /* block */ val x = 1 // trailing
                    /** Doc of f. */
                    fun f() { /* in */ }
                    class N { /** n */ fun g() {} }
                }
                """);
        final PsiFile java = myFixture.addFileToProject("pj/C.java", """
                package pj;
                /** Doc of C.
                 * second */
                class C {
                    // line
                    /* block */ int x = 1; // trailing
                    /** Doc of f. */
                    void f() { /* in */ }
                    static class N { /** n */ void g() {} }
                }
                """);
        final List<PsiFile> files = List.of(kotlin, java);
        final Map<String, Double> classes = calculate(ClassMetrics.JAVADOC_LINES_OF_CODE, files);
        assertEquals(3.0, classes.get("pk.C"));
        assertEquals(3.0, classes.get("pj.C"));
        assertEquals(1.0, classes.get("pk.C.N"));
        assertEquals(classes.get("pj.C.N"), classes.get("pk.C.N"));
        final Map<String, Double> methods = calculate(MethodMetrics.JAVADOC_LINES_OF_CODE, files);
        assertEquals(1.0, methods.get("pk.C.f()"));
        assertEquals(1.0, methods.get("pj.C.f"));
        final Map<String, Double> packages = calculate(PackageMetrics.JAVADOC_LINES_OF_CODE, files);
        assertEquals(4.0, packages.get("pk"));
        assertEquals(packages.get("pj"), packages.get("pk"));
    }

    public void testAJavaFileInTheSamePackageSumsInTheSameRow() {
        final PsiFile java = myFixture.addFileToProject("p/J.java", "package p;\n/** d */\nclass J {}");
        final List<PsiFile> files = List.of(documentation().get(0), java);
        assertEquals(Map.of("p", 15.0), calculate(PackageMetrics.JAVADOC_LINES_OF_CODE, files));
    }

    public void testAnEnumEntryBodyCountsOnceInTheEnum() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/K.kt", """
                package p
                enum class En(val x: Int) { /** a */ A(1) { /** b */ override fun f() = 2 }; open fun f() = 0 }
                """));
        assertEquals(2.0, calculate(ClassMetrics.JAVADOC_LINES_OF_CODE, files).get("p.En"));
    }

    public void testKotlinOfAnotherPlatformGivesNoRow() {
        final List<PsiFile> files = documentation();
        KotlinPlatformUtils.setForcedTargetPlatform((KtFile) files.get(0), JsPlatforms.INSTANCE.getDefaultJsPlatform());
        assertNull(calculate(PackageMetrics.JAVADOC_LINES_OF_CODE, files).get("p"));
    }

    public void testAScriptGivesNoRow() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/s.kts", "/** doc */\nval a = 1\n"));
        assertNull(calculate(PackageMetrics.JAVADOC_LINES_OF_CODE, files).get("p"));
    }
}
