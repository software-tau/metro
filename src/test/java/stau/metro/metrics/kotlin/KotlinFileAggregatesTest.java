package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.idea.base.platforms.KotlinPlatformUtils;
import org.jetbrains.kotlin.platform.js.JsPlatforms;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;

/// The aggregates that already count the comments of a Kotlin file, pinned so that no later task adds a contribution
/// that counts them twice. The documentation fixture alone gives these values before and after the comment measures
/// of the rows.
public class KotlinFileAggregatesTest extends MetricTestCase {

    private static final String MODULE = "light_idea_test_case";
    private static final double RATIO = 19.0 / 27.0;
    private static final double TRUE_RATIO = 11.0 / 16.0;

    private List<PsiFile> files() {
        return List.of(myFixture.addFileToProject("p/K.kt", KotlinCommentsTest.DOCUMENTATION));
    }

    public void testCommentLinesOfEveryLevel() {
        final List<PsiFile> files = files();
        assertEquals(19.0, calculate(PackageMetrics.COMMENT_LINES_OF_CODE, files).get("p"));
        assertEquals(19.0, calculate(PackageMetrics.COMMENT_LINES_OF_CODE_RECURSIVE, files).get("p"));
        assertEquals(19.0, calculate(ModuleMetrics.COMMENT_LINES_OF_CODE, files).get(MODULE));
        assertEquals(19.0, calculate(ProjectMetrics.COMMENT_LINES_OF_CODE, files).get("project"));
        assertEquals(19.0, calculate(FileTypeMetrics.COMMENT_LINES_OF_CODE, files).get("Kotlin"));
    }

    public void testCommentRatioOfEveryLevel() {
        final List<PsiFile> files = files();
        assertEquals(RATIO, calculate(PackageMetrics.COMMENT_RATIO, files).get("p"), 1e-9);
        assertEquals(RATIO, calculate(ModuleMetrics.COMMENT_RATIO, files).get(MODULE), 1e-9);
        assertEquals(RATIO, calculate(ProjectMetrics.COMMENT_RATIO, files).get("project"), 1e-9);
        assertEquals(RATIO, calculate(FileTypeMetrics.COMMENT_RATIO, files).get("Kotlin"), 1e-9);
    }

    public void testTrueCommentRatioOfEveryLevel() {
        final List<PsiFile> files = files();
        assertEquals(TRUE_RATIO, calculate(PackageMetrics.TRUE_COMMENT_RATIO, files).get("p"), 1e-9);
        assertEquals(TRUE_RATIO, calculate(ModuleMetrics.TRUE_COMMENT_RATIO, files).get(MODULE), 1e-9);
        assertEquals(TRUE_RATIO, calculate(ProjectMetrics.TRUE_COMMENT_RATIO, files).get("project"), 1e-9);
    }

    public void testTodoCommentsOfEveryLevel() {
        final List<PsiFile> files = files();
        assertEquals(1.0, calculate(PackageMetrics.TODO_COMMENT_COUNT, files).get("p"));
        assertEquals(1.0, calculate(ModuleMetrics.TODO_COMMENT_COUNT, files).get(MODULE));
        assertEquals(1.0, calculate(ProjectMetrics.TODO_COMMENT_COUNT, files).get("project"));
        assertEquals(1.0, calculate(FileTypeMetrics.TODO_COMMENT_COUNT, files).get("Kotlin"));
    }

    public void testKotlinOfAnotherPlatformStillCountsItsComments() {
        final List<PsiFile> files = files();
        KotlinPlatformUtils.setForcedTargetPlatform((KtFile) files.get(0), JsPlatforms.INSTANCE.getDefaultJsPlatform());
        assertEquals(19.0, calculate(PackageMetrics.COMMENT_LINES_OF_CODE, files).get("p"));
    }

    public void testTheLinesOfAKotlinFileUnderATestRootCountAsTestLines() {
        underTestRoot(() -> {
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/u/U.kt", "package u\nclass U\n"));
            assertEquals(2.0, calculate(PackageMetrics.LINES_OF_TEST_CODE, files).get("u"));
            assertEquals(2.0, calculate(PackageMetrics.SOURCE_LINES_OF_CODE_TEST, files).get("u"));
            assertEquals(1.0, calculate(PackageMetrics.TEST_RATIO, files).get("u"));
            assertEquals(2.0, calculate(ModuleMetrics.LINES_OF_TEST_CODE, files).get(MODULE));
            assertEquals(2.0, calculate(ProjectMetrics.LINES_OF_TEST_CODE, files).get("project"));
        });
    }
}
