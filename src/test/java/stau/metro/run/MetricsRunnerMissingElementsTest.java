package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.ExtensionTestUtil;
import org.jdom.Element;
import stau.metro.baseline.Acceptances;
import stau.metro.core.LanguageSupport;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.SharedRunSettings;

import java.util.List;

/// MTR-185: what a run records, when it measures, to tell elements that exist but it could not measure: files of a
/// language without its support and where its measurement settings came from. The unloaded modules, which a light
/// project cannot have, are in [MetricsRunnerUnloadedModulesTest].
public class MetricsRunnerMissingElementsTest extends MetricsRunnerTestCase {

    // A run of the whole project, with its origin as the IDE and the CI command set it
    private MetricsRun wholeProject() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsRun run = calculateInBackground(profile(MethodMetrics.CYCLOMATIC_COMPLEXITY), scope);
        run.setScope(scope);
        return run;
    }

    // With its support (the Kotlin plugin of the test IDE) a Kotlin file is measured; without any support, as with the
    // Kotlin plugin disabled, the run still measures the Java files but records that the Kotlin ones were left out,
    // and so it does not decide which elements are missing
    public void testAKotlinFileWithoutItsSupportIsAnUnmeasuredLanguage() {
        myFixture.addClass("package p; public class A { void m() {} }");
        myFixture.addFileToProject("p/K.kt", "package p\nclass K { fun f() = 1 }\n");

        final MetricsRun withKotlin = wholeProject();
        assertFalse(withKotlin.hasUnmeasuredLanguage());
        assertTrue(withKotlin.getSourceFiles() > 0);

        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());
        final MetricsRun withoutKotlin = wholeProject();
        assertTrue(withoutKotlin.hasUnmeasuredLanguage());
        assertEquals(1, withoutKotlin.getSourceFiles());
        assertEquals(Acceptances.Undecidable.UNMEASURED_LANGUAGE, Acceptances.undecidable(withoutKotlin));
    }

    // With the Kotlin support, the Kotlin scripts and the Gradle scripts that the default measurement settings leave
    // out are a matter of those settings, not files of a language the run could not measure
    public void testScriptsLeftOutByTheSettingsAreNotAnUnmeasuredLanguage() {
        myFixture.addClass("package p; public class A { void m() {} }");
        myFixture.addFileToProject("build.gradle.kts", "plugins { java }\n");
        myFixture.addFileToProject("tools/setup.kts", "println(\"setup\")\n");
        assertFalse(RunSettings.effective(getProject()).measureKotlinScripts());

        final MetricsRun run = wholeProject();

        assertFalse(run.hasUnmeasuredLanguage());
        assertNull(Acceptances.undecidable(run));
    }

    // Only a run of the whole project, the only one that may prune, looks for them: any other leaves it unknown, which
    // never counts as having measured every element
    public void testOnlyARunOfTheWholeProjectLooksForUnmeasuredLanguages() {
        myFixture.addClass("package p; public class A { void m() {} }");
        final AnalysisScope module = new AnalysisScope(getModule());

        final MetricsRun run = calculateInBackground(profile(MethodMetrics.CYCLOMATIC_COMPLEXITY), module);
        run.setScope(module);

        assertTrue(run.hasUnmeasuredLanguage());
        assertFalse(wholeProject().hasUnmeasuredLanguage());
        assertEquals(Acceptances.Undecidable.PART_OF_THE_PROJECT, Acceptances.undecidable(run));
    }

    // A run of the changed files looks among them, to say why it measured none: a Kotlin file of the project counts,
    // and a script that the settings leave out would not be measured with its support either. It never prunes
    public void testARunOfTheChangedFilesLooksForUnmeasuredLanguagesAmongThem() {
        final VirtualFile java = myFixture.addClass("package p; public class A { void m() {} }").getContainingFile()
                .getVirtualFile();
        final VirtualFile kotlin = myFixture.addFileToProject("p/K.kt", "package p\nclass K\n").getVirtualFile();
        final VirtualFile script = myFixture.addFileToProject("build.gradle.kts", "plugins { java }\n")
                .getVirtualFile();
        final FakeChangedFilesProvider provider = new FakeChangedFilesProvider(List.of(java, kotlin))
                .install(getTestRootDisposable());
        assertFalse(changedFiles().hasUnmeasuredLanguage());

        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());
        final MetricsRun withoutKotlin = changedFiles();
        assertTrue(withoutKotlin.hasUnmeasuredLanguage());
        assertEquals(Acceptances.Undecidable.PART_OF_THE_PROJECT, Acceptances.undecidable(withoutKotlin));

        provider.files = List.of(java, script);
        assertFalse(changedFiles().hasUnmeasuredLanguage());
        SharedRunSettings.share(getProject(), new RunSettings(false, true, true, false), getTestRootDisposable());
        assertTrue(changedFiles().hasUnmeasuredLanguage());
    }

    // Any file may be among the changed ones, also one whose name has no extension
    public void testAChangedFileWithoutExtensionIsNotAnUnmeasuredLanguage() {
        final VirtualFile java = myFixture.addClass("package p; public class A { void m() {} }").getContainingFile()
                .getVirtualFile();
        final VirtualFile license = myFixture.addFileToProject("LICENSE", "Do as you like.\n").getVirtualFile();
        assertNull(license.getExtension());
        new FakeChangedFilesProvider(List.of(license, java)).install(getTestRootDisposable());

        final MetricsRun run = changedFiles();

        assertFalse(run.hasUnmeasuredLanguage());
        assertEquals(1, run.getSourceFiles());
    }

    // A run of the files changed since a reference
    private MetricsRun changedFiles() {
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", null);
        final MetricsRun run = calculateInBackground(profile(MethodMetrics.CYCLOMATIC_COMPLEXITY), scope);
        run.setScope(scope);
        return run;
    }

    // Without Kotlin files, a missing support leaves nothing out
    public void testJavaAloneWithoutSupportsLeavesNothingOut() {
        myFixture.addClass("package p; public class A { void m() {} }");
        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());

        final MetricsRun run = wholeProject();

        assertFalse(run.hasUnmeasuredLanguage());
        assertNull(Acceptances.undecidable(run));
    }

    // The settings of the IDE when the project shares none, shared ones, and a shared file this version did not read
    // exactly
    public void testTheSourceOfTheMeasurementSettingsIsRecorded() throws Exception {
        myFixture.addClass("package p; public class A { void m() {} }");
        assertEquals(MetricsRun.SettingsSource.IDE, wholeProject().getSettingsSource());

        SharedRunSettings.share(getProject(), RunSettings.DEFAULT, getTestRootDisposable());
        assertEquals(MetricsRun.SettingsSource.SHARED, wholeProject().getSettingsSource());

        final ProjectRunSettings store = ProjectRunSettings.getInstance(getProject());
        store.loadState(JDOMUtil.load("""
                <state formatVersion="2">
                  <option name="includeGeneratedCode" value="false" />
                  <option name="measureEverything" value="true" />
                </state>"""));
        try {
            assertTrue(store.isReadOnly());
            final MetricsRun inexact = wholeProject();
            assertEquals(MetricsRun.SettingsSource.SHARED_INEXACT, inexact.getSettingsSource());
            assertEquals(Acceptances.Undecidable.INEXACT_SETTINGS, Acceptances.undecidable(inexact));
        } finally {
            store.loadState(new Element("state"));
        }
    }
}
