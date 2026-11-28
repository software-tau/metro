package stau.metro.testutil;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiJavaFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;

public class RecordingResultSinkTest extends BasePlatformTestCase {

    private PsiClass aClass() {
        return ((PsiJavaFile) myFixture.addFileToProject("A.java", "class A { }")).getClasses()[0];
    }

    public void testRejectsAnElementOfAnotherLevel() {
        final RecordingResultSink sink = new RecordingResultSink();

        try {
            sink.record(MethodMetrics.LINES_OF_CODE, aClass(), 1.0);
            fail("A class is not a method");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains(MethodMetrics.LINES_OF_CODE.getId()));
            assertTrue(expected.getMessage(), expected.getMessage().contains("METHOD"));
        }
        assertTrue(sink.getValues().isEmpty());
    }

    public void testRecordsAnElementOfTheLevelOfTheMetric() {
        final RecordingResultSink sink = new RecordingResultSink();

        sink.record(ClassMetrics.LINES_OF_CODE, aClass(), 1.0);

        assertEquals(1.0, sink.getValues().get("A"));
    }
}
