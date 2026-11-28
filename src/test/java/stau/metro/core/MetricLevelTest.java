package stau.metro.core;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import junit.framework.TestCase;

import java.util.Arrays;
import java.util.List;

public class MetricLevelTest extends TestCase {

    public void testExportNamesKeepTheFormatOfExports() {
        assertEquals("FileType", MetricLevel.FILE_TYPE.exportName());
        assertEquals("Method", MetricLevel.METHOD.exportName());
        assertEquals(List.of("Method", "Class", "Interface", "Package", "Module", "FileType", "Project"),
                Arrays.stream(MetricLevel.values()).map(MetricLevel::exportName).toList());
    }

    public void testElementTypes() {
        assertEquals(PsiMethod.class, MetricLevel.METHOD.elementType());
        assertEquals(PsiClass.class, MetricLevel.INTERFACE.elementType());
        assertEquals(FileType.class, MetricLevel.FILE_TYPE.elementType());
        assertEquals(Project.class, MetricLevel.PROJECT.elementType());
    }
}
