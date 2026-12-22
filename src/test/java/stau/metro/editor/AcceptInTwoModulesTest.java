package stau.metro.editor;

import com.intellij.analysis.AnalysisScope;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;
import stau.metro.testutil.Languages;
import stau.metro.testutil.Profiles;

import java.util.List;
import java.util.Objects;

/// MTR-196: a method that two modules declare with the same name. Accepted in the editor or in a run of both, it is
/// accepted in its own module only.
public class AcceptInTwoModulesTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String APP = LightProjectDescriptor.TEST_MODULE_NAME;
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    private static final String COMPLEX = "Cyclomatic Complexity is 12: beyond the warning threshold (> 10)";

    private VirtualFile libSrc;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB + "_src");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            TestDialogManager.setTestInputDialog(null);
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    public void testJava() {
        check("p/Shop.java", "package p;\n\nclass Shop {\n" + MetricHintsTest.javaBranches("branchy", 11) + "}\n",
                "p.Shop.branchy(int)");
    }

    public void testKotlin() {
        check("p/Shops.kt", "package p\n\n" + MetricHintsTest.kotlinBranches("branchy", 11), "p.ShopsKt.branchy(Int)");
    }

    private void check(String path, String text, String plain) {
        final VirtualFile app = myFixture.addFileToProject(path, text).getVirtualFile();
        final VirtualFile lib = VfsTestUtil.createFile(libSrc, path, text);
        final MetricsProfile profile = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        TestDialogManager.setTestInputDialog(message -> "");
        Profiles.withSelected(profile, () -> Languages.english(() -> {
            assertEquals(1, complexIn(lib));
            assertEquals(1, complexIn(app));
            myFixture.getEditor().getCaretModel().moveToOffset(text.indexOf("branchy"));
            myFixture.launchAction(myFixture.findSingleIntention("Accept Cyclomatic Complexity 12..."));

            assertEquals(0, complexIn(app));
            assertEquals("the one of the other module is another method", 1, complexIn(lib));
            return null;
        }));

        final Acceptance expected = new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, plain + " [" + APP + "]", 12,
                null);
        assertEquals(List.of(expected), ProjectBaseline.acceptancesOf(getProject()).all());
        final MetricsRun run = BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()), profile, 60_000);
        assertEquals("the entry of a run of the project", expected,
                Acceptances.NONE.withBaselineOf(run, profile).acceptances().get(expected.key()));
    }

    private long complexIn(VirtualFile file) {
        myFixture.enableInspections(new ThresholdInspection());
        myFixture.configureFromExistingVirtualFile(file);
        return myFixture.doHighlighting().stream().map(HighlightInfo::getDescription).filter(Objects::nonNull)
                .filter(COMPLEX::equals).count();
    }
}
