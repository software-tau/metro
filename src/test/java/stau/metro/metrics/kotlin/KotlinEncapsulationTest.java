package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The Kotlin classes in the encapsulation ratio of packages and modules: each class with a row outside the tests
/// counts, and it is encapsulated if it is `private` or if no code of another package (or module) uses it. A Kotlin
/// `import` names a class without using it, whether the class is of Kotlin or of Java.
public class KotlinEncapsulationTest extends MetricTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return KotlinPlatforms.WITH_JS_MODULE;
    }

    private static final String MODULE = "light_idea_test_case";

    private static final String KOTLIN = """
            package m
            class Pub
            internal class Inter
            private class Priv
            class OnlyImported
            class OnlyKDoc
            class Unused
            class Outer { class Nested; private class Hidden }
            annotation class An
            fun topFn() {}
            """;

    private static final String USER = """
            package x
            import m.OnlyImported
            import m.Pub
            import m.JD
            import m.topFn
            fun use(p: Pub, i: m.Inter, n: m.Outer.Nested) { topFn(); m.JE() }
            /** [m.OnlyKDoc] */ @m.An fun doc() {}
            """;

    /// `m/D.kt`, `m/JD.java`, `m/JE.java` and `x/U.kt`, in that order.
    private List<PsiFile> fixture() {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("m/D.kt", KOTLIN));
        files.add(myFixture.addFileToProject("m/JD.java", "package m;\npublic class JD {}\n"));
        files.add(myFixture.addFileToProject("m/JE.java", "package m;\npublic class JE {}\n"));
        files.add(myFixture.addFileToProject("x/U.kt", USER));
        return files;
    }

    // encapsulated: Priv, OnlyImported, OnlyKDoc, Unused, Outer.Hidden and JD, of the 10 Kotlin and 2 Java classes;
    // x has no classes, so no row
    public void testThePackageAndModuleRatiosOfKotlinAndJavaClasses() {
        final List<PsiFile> files = fixture();
        assertEquals(Map.of("m", 0.5), calculate(PackageMetrics.ENCAPSULATION_RATIO, files));
        assertEquals(Map.of(MODULE, 1.0), calculate(ModuleMetrics.ENCAPSULATION_RATIO, files));
    }

    public void testAKotlinClassOnlyImportedIsEncapsulated() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("m/D.kt", "package m\nclass OnlyImported\n"),
                myFixture.addFileToProject("x/U.kt", "package x\nimport m.OnlyImported\n"));
        assertEquals(Map.of("m", 1.0), calculate(PackageMetrics.ENCAPSULATION_RATIO, files));
    }

    public void testTheFileClassDoesNotCount() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("m/F.kt", "package m\nfun f() {}\n"),
                myFixture.addFileToProject("x/U.kt", "package x\nfun g() { m.f() }\n"));
        assertEquals(Map.of(), calculate(PackageMetrics.ENCAPSULATION_RATIO, files));
    }

    // the test class adds nothing to the denominator, and the use of Unused from a test does not count
    public void testTheTestsNeitherCountNorUse() {
        underTestRoot(() -> {
            final List<PsiFile> files = fixture();
            files.add(myFixture.addFileToProject("tests/m/T.kt", "package m\nclass T\n"));
            files.add(myFixture.addFileToProject("tests/x/T2.kt", "package x\nfun t(u: m.Unused) {}\n"));
            assertEquals(Map.of("m", 0.5), calculate(PackageMetrics.ENCAPSULATION_RATIO, files));
        });
    }

    public void testTwoRunsGiveTheSameValues() {
        final List<PsiFile> files = fixture();
        final Map<String, Double> first = calculate(PackageMetrics.ENCAPSULATION_RATIO, files);
        assertEquals(Map.of("m", 0.5), first);
        assertEquals(first, calculate(PackageMetrics.ENCAPSULATION_RATIO, files));
    }

    // Kotlin of another platform has no rows: only the two Java classes are left, and JD is encapsulated
    public void testKotlinOfAnotherPlatformDoesNotCount() {
        final List<PsiFile> files = fixture();
        files.set(0, KotlinPlatforms.addJsFile(myFixture, "m/D.kt", KOTLIN));
        assertEquals(Map.of("m", 0.5), calculate(PackageMetrics.ENCAPSULATION_RATIO, files));
    }
}
