package stau.metro.metrics;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.psi.PsiFile;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.metrics.psi.FileTypes;
import stau.metro.testutil.MetricTestCase;

import java.util.List;

/**
 * The XML and HTML metrics look their file type up by name; they must still count only their own files.
 */
public class XmlHtmlFileMetricsTest extends MetricTestCase {

    private List<PsiFile> files() {
        return List.of(
                myFixture.addFileToProject("a.xml", "<a>\n  <b/>\n</a>\n"),
                myFixture.addFileToProject("b.xml", "<b/>\n"),
                myFixture.addFileToProject("page.html", "<html>\n<body></body>\n</html>\n"),
                myFixture.addFileToProject("A.java", "class A {\n}\n"),
                myFixture.addFileToProject("notes.unknownext", "text\n"));
    }

    public void testProjectMetrics() {
        final List<PsiFile> files = files();
        assertEquals(2.0, calculate(ProjectMetrics.NUM_XML_FILES, files).get("project"));
        assertEquals(4.0, calculate(ProjectMetrics.LINES_OF_XML, files).get("project"));
        assertEquals(1.0, calculate(ProjectMetrics.NUM_HTML_FILES, files).get("project"));
        assertEquals(3.0, calculate(ProjectMetrics.LINES_OF_HTML, files).get("project"));
    }

    public void testModuleMetrics() {
        final List<PsiFile> files = files();
        final String module = getModule().getName();
        assertEquals(2.0, calculate(ModuleMetrics.NUM_XML_FILES, files).get(module));
        assertEquals(4.0, calculate(ModuleMetrics.LINES_OF_XML, files).get(module));
        assertEquals(1.0, calculate(ModuleMetrics.NUM_HTML_FILES, files).get(module));
        assertEquals(3.0, calculate(ModuleMetrics.LINES_OF_HTML, files).get(module));
    }

    public void testUnregisteredFileTypeMatchesNoFile() {
        final FileType missing = FileTypes.byName("NoSuchFileType");
        assertNotNull(missing);
        for (PsiFile file : files()) {
            assertNotSame(missing, file.getFileType());
        }
    }
}
