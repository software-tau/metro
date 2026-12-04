package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.run.GeneratedCode;
import stau.metro.testutil.MetricTestCase;

/// A Kotlin file is generated code by the annotations of its classes, as a Java file is: every class of the file,
/// the facade of its top-level declarations included, is annotated with a `Generated` annotation. The light classes
/// need the Analysis API, which refuses the EDT, so each answer is computed in a thread of the pool
/// ([KotlinFixtures#inBackground]).
public class KotlinGeneratedCodeTest extends MetricTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        myFixture.addFileToProject("runtime/Generated.kt", "package runtime\n\nannotation class Generated\n");
        myFixture.addFileToProject("source/Generated.kt",
                "package source\n\n@Retention(AnnotationRetention.SOURCE)\nannotation class Generated\n");
        myFixture.addClass("package javax.annotation.processing; @java.lang.annotation.Retention("
                + "java.lang.annotation.RetentionPolicy.SOURCE) public @interface Generated { String[] value(); }");
    }

    private boolean isGenerated(String path, String text) {
        final PsiFile file = myFixture.addFileToProject(path, text);
        return KotlinFixtures.inBackground(() -> GeneratedCode.isGenerated(file));
    }

    public void testAClassAnnotatedWithAKotlinGeneratedAnnotationIsGenerated() {
        assertTrue(isGenerated("p/A.kt", "package p\n\n@runtime.Generated\nclass A\n"));
    }

    public void testAClassAnnotatedWithTheJavaGeneratedAnnotationIsGenerated() {
        assertTrue(isGenerated("p/B.kt",
                "package p\n\nimport javax.annotation.processing.Generated\n\n@Generated(\"x\")\nclass B\n"));
    }

    public void testAGeneratedAnnotationOfRetentionSourceDoesNotCount() {
        assertFalse(isGenerated("p/C.kt", "package p\n\n@source.Generated\nclass C\n"));
    }

    public void testHandWrittenCodeBesideTheGeneratedClassIsNotGenerated() {
        assertFalse(isGenerated("p/D.kt", "package p\n\n@runtime.Generated\nclass D\n\nclass E\n"));
        assertFalse(isGenerated("p/F.kt", "package p\n\n@runtime.Generated\nclass F\n\nfun f() = 1\n"));
        assertFalse(isGenerated("p/G.kt", "package p\n\nclass G\n"));
    }
}
