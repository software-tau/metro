package stau.metro.ui.ci;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.ci.CiProject;
import stau.metro.ci.CiProvider;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;
import stau.metro.run.PluginVersion;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.IgnoreRule;
import stau.metro.sharing.SharedFilesCheck.Ignored;
import stau.metro.testutil.Languages;
import stau.metro.ui.UserHelp;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jdom.Element;

import static stau.metro.ci.CiProvider.GITHUB;
import static stau.metro.ci.CiProvider.GITLAB;

/// What the dialog shows as the choices change, without writing anything.
public class SetUpCiDialogTest extends BasePlatformTestCase {

    private static final Path ROOT = Path.of("/repository");

    private MetricsProfileRepository repository;
    private MetricsProfile previous;
    private SetUpCiDialog dialog;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        previous = repository.getSelectedProfile();
        repository.setSelectedProfile(prebuilt("quick-health-check"));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            if (dialog != null) {
                Disposer.dispose(dialog.getDisposable());
            }
            repository.setSelectedProfile(previous);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private MetricsProfile prebuilt(String id) {
        return Objects.requireNonNull(repository.getPrebuiltProfile(id));
    }

    private void open(CiProvider provider, Map<String, String> files, List<Ignored> ignored) {
        open(provider, files, ignored, null);
    }

    private void open(CiProvider provider, Map<String, String> files, List<Ignored> ignored,
                      SetUpCiDialog.Results results) {
        dialog = new SetUpCiDialog(getProject(), new CiProject(ROOT, "", provider, null, files, ignored), results);
    }

    public void testItStartsWithWhatTheRepositoryUsesAndTheSimplestJob() {
        open(null, Map.of(), List.of());

        assertTrue(dialog.providerButton(GITHUB).isSelected());
        assertEquals("Creates .github/workflows/metrics.yml", dialog.fileText());
        assertEquals("Create File", dialog.okText());
        assertFalse(dialog.offersToCompare());
        assertFalse(dialog.changedFilesBox().isSelected());
        assertFalse(dialog.warningsBox().isSelected());
        assertFalse(dialog.previewText().contains("--fail-on-warnings"));
        assertFalse("not every repository has it", dialog.publishBox(GITHUB).isSelected());
        assertTrue(dialog.baselineBox().isSelected());
        assertEquals("It measures the project and accepts the hot spots that it has now. The job then fails only with "
                + "errors that are new or worse. Without a baseline, the first run usually fails.",
                dialog.baselineText());
        assertEquals("", dialog.otherText());
        assertEquals("", dialog.profileText());
        assertEquals("", dialog.ignoredText());
        assertFalse(dialog.stopIgnoringBox().isVisible());
        assertFalse(dialog.howToShareLink().isVisible());
        assertNull(dialog.validation());
        assertEquals(UserHelp.CONTINUOUS_INTEGRATION, dialog.getHelpId());
        assertFalse(dialog.previewText().contains("--profile"));
        assertTrue(dialog.previewText().contains("version=" + PluginVersion.get()));
    }

    public void testThePreviewFollowsTheChoices() {
        open(GITHUB, Map.of(), List.of());
        dialog.changedFilesBox().doClick();
        dialog.publishBox(GITHUB).doClick();
        dialog.profilesCombo().setItem(prebuilt("complexity"));

        assertTrue(dialog.previewText().contains("--changed-since \"origin/$BASE_REF\""));
        assertTrue(dialog.previewText().contains("github/codeql-action/upload-sarif@v4"));
        assertTrue(dialog.previewText().contains("--profile \"complexity\""));
        assertEquals(dialog.previewText(), dialog.choices().text());

        dialog.providerButton(GITLAB).doClick();
        assertEquals("In a merge request, check only the files that it changes", dialog.changedFilesBox().getText());
        assertEquals("Creates .gitlab-ci.yml", dialog.fileText());
        assertTrue(dialog.publishBox(GITLAB).isVisible());
        assertFalse(dialog.publishBox(GITHUB).isVisible());
        assertTrue(dialog.previewText().contains("codequality: build/metrics/metrics.codequality.json"));
        assertEquals(dialog.previewText(), dialog.choices().text());
    }

    // What makes the job fail is said where it is chosen
    public void testFailingWithWarningsToo() {
        open(GITLAB, Map.of(), List.of());
        dialog.warningsBox().doClick();

        assertTrue(dialog.previewText().contains("--fail-on-warnings"));
        assertEquals(dialog.previewText(), dialog.choices().text());
        assertTrue(dialog.baselineText(), dialog.baselineText().contains("fails only with hot spots that are new"));

        dialog.warningsBox().doClick();
        assertFalse(dialog.previewText().contains("--fail-on-warnings"));
        assertTrue(dialog.baselineText(), dialog.baselineText().contains("fails only with errors that are new"));
    }

    public void testAnotherJobThatIsThereIsNamed() {
        open(GITHUB, Map.of(".github/workflows/ci.yml", "run: idea.sh stau-metro .\n"), List.of());

        assertEquals(".github/workflows/ci.yml already runs Stau Metro. This job would be one more.",
                dialog.otherText());
    }

    // The command would take the name for a file
    public void testAProfileThatTheCommandCannotNameIsRefused() throws Exception {
        final MetricsProfile file = repository.createEmptyProfile("mine.xml");
        try {
            open(GITHUB, Map.of(), List.of());
            assertEquals(file, dialog.profilesCombo().getItem());

            assertEquals("The command cannot find a profile with this name. Rename it in Metrics Profiles..., or "
                    + "choose another one.", Objects.requireNonNull(dialog.validation()).message);
            dialog.profilesCombo().setItem(prebuilt("complexity"));
            assertNull(dialog.validation());
        } finally {
            repository.deleteProfile(file);
        }
    }

    // The job could not find the copy. A profile that the job sees already needs none
    public void testAProfileThatCannotBeCopiedToTheProjectIsRefused() throws Exception {
        final MetricsProfile mine = repository.createEmptyProfile("ci dialog test");
        final ProjectProfiles profiles = ProjectProfiles.getInstance(getProject());
        try {
            profiles.loadState(new Element("state").setAttribute("formatVersion", "99"));
            open(GITHUB, Map.of(), List.of());
            assertEquals(mine, dialog.profilesCombo().getItem());

            assertEquals("A copy of this profile cannot be saved in the project. " + SharedFiles.pathOf(getProject(),
                            ProjectProfiles.FILE_NAME) + " has a format that this version of Stau Metro does not know, "
                            + "so the file is not changed. Update the plugin to change it.",
                    Objects.requireNonNull(dialog.validation()).message);
            dialog.profilesCombo().setItem(prebuilt("complexity"));
            assertNull(dialog.validation());
        } finally {
            profiles.noStateLoaded();
            repository.deleteProfile(mine);
        }
    }

    // What the plugin cannot change is told with its place, only while the job needs the file
    public void testARuleThatThePluginDoesNotChange() {
        final String baseline = SharedFiles.pathOf(getProject(), ProjectBaseline.FILE_NAME);
        open(GITHUB, Map.of(), List.of(new Ignored(ProjectBaseline.FILE_NAME,
                new IgnoreRule(Path.of("/home/me/.ignore"), 3, ".*"), false)));

        assertEquals("The job will not find " + baseline + ": the rule .* in line 3 of .ignore makes Git ignore it.",
                dialog.ignoredText());
        assertTrue(dialog.howToShareLink().isVisible());
        assertFalse(dialog.stopIgnoringBox().isVisible());
        assertEquals(List.of(), dialog.choices().stopIgnoring());
        assertEquals(List.of(ProjectBaseline.FILE_NAME), dialog.choices().told());

        dialog.baselineBox().doClick();
        assertEquals("", dialog.ignoredText());
        assertFalse(dialog.howToShareLink().isVisible());
    }

    public void testInSpanish() {
        Languages.spanish(() -> {
            open(GITHUB, Map.of(), List.of());
            assertEquals("Configurar la integración continua", dialog.getTitle());
            assertEquals("Crea .github/workflows/metrics.yml", dialog.fileText());
            assertEquals("Crear el fichero", dialog.okText());
        });
    }

    // The baseline of one profile does not cover the job of another
    public void testItProposesTheProfileOfTheResultsItIsOpenedFrom() {
        repository.setSelectedProfile(prebuilt("design-smells"));
        open(GITHUB, Map.of(), List.of(), new SetUpCiDialog.Results(prebuilt("complexity"), 3, 5));

        assertEquals(prebuilt("complexity"), dialog.choices().profile());
    }

    // One accepted value is not a baseline that lets the job pass. Accepting the rest is offered and not chosen, as the
    // project decided about something already
    public void testAProjectThatAcceptsLittleIsToldThatTheJobWouldFail() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(
                MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Big.m0()", 100, null)));
        try {
            open(GITHUB, Map.of(), List.of(), new SetUpCiDialog.Results(prebuilt("complexity"), 1, 5));
            assertTrue(dialog.baselineBox().isVisible());
            assertFalse(dialog.baselineBox().isSelected());
            assertEquals("Update the project baseline", dialog.baselineBox().getText());
            assertEquals("These results have 1 element beyond an error threshold that the project does not accept, and "
                    + "the job would fail. This measures the project and accepts the hot spots that it has now.",
                    dialog.baselineText());
            assertFalse(dialog.choices().baseline());
            dialog.baselineBox().doClick();
            assertTrue(dialog.choices().baseline());

            dialog.warningsBox().doClick();
            assertTrue(dialog.baselineText(), dialog.baselineText().startsWith("These results have 5 hot spots that"));
            // the results say nothing of another profile
            dialog.profilesCombo().setItem(prebuilt("design-smells"));
            assertFalse(dialog.baselineBox().isVisible());
            assertFalse(dialog.choices().baseline());
        } finally {
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        }
    }

    public void testAProjectWhoseBaselineCoversTheResultsIsNotOfferedAnother() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(
                MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Big.m0()", 100, null)));
        try {
            open(GITHUB, Map.of(), List.of(), new SetUpCiDialog.Results(prebuilt("complexity"), 0, 5));
            assertFalse(dialog.baselineBox().isVisible());
            assertFalse(dialog.choices().baseline());
        } finally {
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        }
    }
}
