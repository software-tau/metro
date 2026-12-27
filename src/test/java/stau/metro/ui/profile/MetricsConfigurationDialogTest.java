package stau.metro.ui.profile;

import com.intellij.openapi.ui.ComboBoxWithWidePopup;
import com.intellij.openapi.ui.ComponentValidator;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialog;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Profiles;
import stau.metro.ui.UserHelp;
import stau.metro.ui.WrappingLabel;
import stau.metro.ui.thresholds.ThresholdEditorAccess;

import javax.swing.*;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public class MetricsConfigurationDialogTest extends ConfigurationDialogTestCase {

    // The dialog had no help button; the platform shows it when the dialog has the help action
    public void testTheDialogHasAButtonForTheHelpOfThePlugin() {
        assertTrue(Stream.of(dialog.createActions())
                .anyMatch(action -> action.getClass().getSimpleName().equals("HelpAction")));
        assertEquals(UserHelp.PROFILES, dialog.getHelpId());
    }

    // D-01: with no profile shown, toggling does nothing instead of throwing
    public void testToggleWithoutAProfileDoesNothing() {
        final List<MetricInstance> toggled = new ArrayList<>();
        final MetricTree tree = new MetricTree(() -> null, new MetricTree.ToggleListener() {
            @Override
            public void metricToggled(MetricInstance instance) {
                toggled.add(instance);
            }

            @Override
            public void groupToggled() {
                toggled.add(null);
            }
        });

        tree.toggleSelectedNodes();

        assertTrue(toggled.isEmpty());
    }

    // D-04: the dialog has a single title, the one it shows. MTR-110: without the ellipsis of the button that opens it
    public void testDialogTitleIsMetricsProfiles() {
        assertEquals(MetroBundle.message("ui.profile.manage.title"), dialog.getTitle());
        assertFalse(dialog.getTitle(), dialog.getTitle().endsWith("..."));
        assertEquals(MetroBundle.message("ui.profile.manage"), dialog.getTitle() + "...");
    }

    // MTR-110: the popup is as wide as its widest item, and a longer header of a section is cut with an ellipsis
    public void testTheHeadersOfTheAddMenuAreNoLongerThanItsItems() {
        for (final Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                final int widest = Stream.of("ui.profile.add-duplicate", "ui.profile.add-blank", "ui.profile.import")
                        .mapToInt(key -> MetroBundle.message(key).length()).max().orElseThrow();
                for (final String key : List.of("ui.profile.add.section.ide", "ui.profile.add.section.project")) {
                    final String header = MetroBundle.message(key);
                    assertTrue(header, header.length() <= widest);
                }
                return null;
            });
        }
    }

    public void testTheDialogOpensOnTheSelectedProfile() {
        assertSame(quickHealthCheck, dialog.profilesDropdown().getSelectedItem());
    }

    public void testEditorFollowsTheProfileChosenInTheCombo() {
        selectMetric(CYCLOMATIC);
        final JComboBox<?> mode =
                ThresholdEditorAccess.modeBox(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING);
        assertFalse(mode.isEnabled());

        dialog.profilesDropdown().setSelectedItem(copy);

        assertTrue(mode.isEnabled());
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
        assertEquals(ThresholdSetting.OFF,
                copy.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals(ThresholdSetting.INHERIT,
                quickHealthCheck.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    public void testEditorFollowsTheProfileShownAfterADeletion() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final JComboBox<?> mode =
                ThresholdEditorAccess.modeBox(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
        TestDialogManager.setTestDialog(TestDialog.YES, getTestRootDisposable());

        dialog.deleteButton().doClick();

        final MetricsProfile shown = (MetricsProfile) dialog.profilesDropdown().getSelectedItem();
        assertNotNull(shown);
        assertNotSame(copy, shown);
        final MetricInstance instance = shown.getMetricInstance(CYCLOMATIC);
        assertNotNull(instance);
        assertEquals(ThresholdSetting.INHERIT, instance.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals("REFERENCE",
                ThresholdEditorAccess.mode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals(!shown.isPrebuilt() && instance.isEnabled(), mode.isEnabled());
    }

    // U3: Delete asks before it deletes
    public void testDeleteAsksAndKeepsTheProfileWhenTheAnswerIsNo() {
        dialog.profilesDropdown().setSelectedItem(copy);
        TestDialogManager.setTestDialog(TestDialog.NO, getTestRootDisposable());

        dialog.deleteButton().doClick();

        assertSame(copy, repository.getProfileByName(copy.getName()));
        assertSame(copy, dialog.profilesDropdown().getSelectedItem());
        assertTrue(MetricsProfileRepository.profileFile(copy.getName()).exists());
    }

    // U3: Cancel puts back the profile that was selected when the dialog opened
    public void testCancelRestoresTheProfileSelectedWhenTheDialogOpened() {
        dialog.profilesDropdown().setSelectedItem(copy);
        assertSame(copy, repository.getSelectedProfile());

        dialog.doCancelAction();

        assertSame(quickHealthCheck, repository.getSelectedProfile());
        assertEquals(PrebuiltMetricProfile.QUICK_HEALTH_CHECK,
                StauMetroConfig.getInstance().getSelectedProfile());
    }

    public void testCancelAfterApplyKeepsTheAppliedSelection() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
        dialog.clickApply();
        assertFalse(dialog.isApplyEnabled());
        dialog.profilesDropdown().setSelectedItem(quickHealthCheck);

        dialog.doCancelAction();

        assertEquals(copy.getName(), repository.getSelectedProfile().getName());
    }

    public void testCancelSelectsTheReloadedInitialProfile() {
        repository.setSelectedProfile(copy);
        final MetricsConfigurationDialog second = new MetricsConfigurationDialog(getProject(), repository);
        try {
            final DefaultMutableTreeNode root = (DefaultMutableTreeNode) second.metricsTree().getModel().getRoot();
            final Enumeration<?> nodes = root.depthFirstEnumeration();
            while (nodes.hasMoreElements()) {
                final DefaultMutableTreeNode node = (DefaultMutableTreeNode) nodes.nextElement();
                if (node.getUserObject() instanceof MetricInstance instance
                        && instance.getMetric().getId().equals(CYCLOMATIC)) {
                    second.metricsTree().setSelectionPath(new TreePath(node.getPath()));
                    break;
                }
            }
            ThresholdEditorAccess.selectMode(second.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
            second.profilesDropdown().setSelectedItem(quickHealthCheck);

            second.doCancelAction();

            final MetricsProfile selected = repository.getSelectedProfile();
            assertNotNull(selected);
            assertFalse(selected.isPrebuilt());
            assertEquals(copy.getName(), selected.getName());
            assertEquals(ThresholdSetting.INHERIT,
                    selected.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        } finally {
            Disposer.dispose(second.getDisposable());
        }
    }

    public void testCancelAfterDeletingTheInitialProfileKeepsWhatDeleteChose() {
        repository.setSelectedProfile(copy);
        final MetricsConfigurationDialog second = new MetricsConfigurationDialog(getProject(), repository);
        try {
            TestDialogManager.setTestDialog(TestDialog.YES, getTestRootDisposable());
            second.deleteButton().doClick();
            final MetricsProfile chosen = repository.getSelectedProfile();

            second.doCancelAction();

            assertSame(chosen, repository.getSelectedProfile());
        } finally {
            Disposer.dispose(second.getDisposable());
        }
    }

    private void turnOffTheCyclomaticWarningOfTheCopyAndShowTheQuickHealthCheck() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
        dialog.profilesDropdown().setSelectedItem(quickHealthCheck);
    }

    // U2: the edits of a profile left for another one stay pending
    public void testApplyStaysEnabledForTheEditsOfAProfileLeftForAnother() {
        turnOffTheCyclomaticWarningOfTheCopyAndShowTheQuickHealthCheck();

        assertTrue(dialog.isApplyEnabled());
    }

    // U2: Cancel discards the edits of every profile, not only those of the one shown last
    public void testCancelDiscardsTheEditsOfAProfileLeftForAnother() {
        turnOffTheCyclomaticWarningOfTheCopyAndShowTheQuickHealthCheck();

        dialog.doCancelAction();

        final MetricsProfile stored = repository.getProfileByName(copy.getName());
        assertEquals(ThresholdSetting.INHERIT,
                stored.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    private File blockTheFileOfTheCopy() throws IOException {
        final File blocker = MetricsProfileRepository.profileFile(copy.getName());
        FileUtil.delete(blocker);
        Files.createDirectories(blocker.toPath());
        Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
        return blocker;
    }

    public void testCancelDiscardsTheEditsWhenTheFileCannotBeRead() throws IOException {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
        final File blocker = blockTheFileOfTheCopy();
        try {
            dialog.doCancelAction();

            assertEquals(ThresholdSetting.INHERIT, repository.getProfileByName(copy.getName())
                    .getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        } finally {
            FileUtil.delete(blocker);
        }
    }

    public void testCancelRestoresWhatApplySavedWhenTheFileCannotBeRead() throws IOException {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
        dialog.clickApply();
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "REFERENCE");
        final File blocker = blockTheFileOfTheCopy();
        try {
            dialog.doCancelAction();

            assertEquals(ThresholdSetting.OFF, repository.getProfileByName(copy.getName())
                    .getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        } finally {
            FileUtil.delete(blocker);
        }
    }

    // A prebuilt profile was all grey without a word; the note says why and copies it
    public void testTheNoteOfAPrebuiltProfileCopiesIt() throws IOException {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            Disposer.dispose(dialog.getDisposable());
            dialog = new MetricsConfigurationDialog(getProject(), repository);
            return null;
        });
        assertEquals("Built-in profile, read-only.", ((JLabel) dialog.originNote().getComponent(0)).getText());
        final String name = repository.generateNewProfileName("dialog test note");
        final List<String> asked = new ArrayList<>();
        TestDialogManager.setTestInputDialog(message -> {
            asked.add(message);
            return name;
        });
        try {
            ((AbstractButton) dialog.originNote().getComponent(1)).doClick();

            final MetricsProfile created = repository.getProfileByName(name);
            assertNotNull(created);
            assertSame(created, dialog.profilesDropdown().getSelectedItem());
            // Before it is created, the dialog says where the copy goes; then the note of the copy does
            assertTrue(asked.toString(), asked.get(0).startsWith(MetroBundle.message("profile.note.ide") + "\n"));
            assertEquals(MetroBundle.message("profile.note.ide"), noteText());
            repository.deleteProfile(created);
        } finally {
            TestDialogManager.setTestInputDialog(null);
        }
    }

    private String noteText() {
        return ((WrappingLabel) dialog.originNote().getComponent(0)).getPlainText();
    }

    public void testTheNoteFollowsTheProfileChosen() {
        dialog.profilesDropdown().setSelectedItem(copy);
        assertEquals(1, dialog.originNote().getComponentCount());
        assertEquals(MetroBundle.message("profile.note.ide"), noteText());

        dialog.profilesDropdown().setSelectedItem(quickHealthCheck);
        assertEquals(2, dialog.originNote().getComponentCount());
    }

    public void testAMetricThatIsNotCheckedSaysThatItHasToBe() {
        final String unchecked = MetroBundle.message("threshold.editor.metric.unchecked");
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        assertFalse(unchecked.equals(ThresholdEditorAccess.previewText(dialog.thresholdEditor())));

        dialog.metricsTree().toggleSelectedNodes();
        assertEquals(unchecked, ThresholdEditorAccess.previewText(dialog.thresholdEditor()));

        // In a prebuilt profile it would be a wrong lead: the note above says what to do
        dialog.profilesDropdown().setSelectedItem(quickHealthCheck);
        selectMetric(quickHealthCheck.getMetricInstances().stream().filter(instance -> !instance.isEnabled())
                .findFirst().orElseThrow().getMetric().getId());
        assertFalse(unchecked.equals(ThresholdEditorAccess.previewText(dialog.thresholdEditor())));
    }

    public void testTheLineUnderTheTreeCountsTheMetricsEnabledInTheWholeProfile() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final long enabled = copy.getMetricInstances().stream().filter(MetricInstance::isEnabled).count();
        final int total = copy.getMetricInstances().size();
        assertEquals(MetroBundle.message("profile.tree.enabled", enabled, total), dialog.onlyEnabledBox().getText());

        dialog.metricsTree().toggleSelectedNodes();
        assertEquals(MetroBundle.message("profile.tree.enabled", enabled - 1, total), dialog.onlyEnabledBox().getText());

        dialog.filterTree("cyclomatic");
        assertEquals(MetroBundle.message("profile.tree.enabled", enabled - 1, total), dialog.onlyEnabledBox().getText());
    }

    // A value that is not a number is neither in the profile nor in a copy of it: it is corrected first, and the reason
    // is on the value, as when OK is pressed
    public void testAProfileWithAnInvalidThresholdIsNeitherCopiedNorExported() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "CUSTOM");
        final JTextField field =
                ThresholdEditorAccess.valueField(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING);
        field.setText("12a");

        assertEmpty(namesAskedToCopy());
        assertEquals(MetroBundle.message("threshold.editor.invalid.number"), mistakeOn(field));

        field.setText("-1");
        dialog.clickExport();
        assertEquals(MetroBundle.message("threshold.editor.invalid.count"), mistakeOn(field));
    }

    // The value is out of sight: the dialog writes whose it is, whichever button it stops
    public void testAnInvalidThresholdOfAnotherMetricIsWrittenInTheDialog() {
        final String mistake = MetroBundle.message("threshold.invalid.other.metric",
                copy.getMetricInstance(CYCLOMATIC).getMetric().getAbbreviation());
        final List<Runnable> buttons =
                List.of(this::namesAskedToCopy, () -> dialog.clickExport(), () -> dialog.clickApply());
        for (Runnable button : buttons) {
            typeAnInvalidCustomThresholdInTheCopy();
            selectMetric("method.loc");
            assertFalse(isWritten(mistake));

            button.run();

            assertTrue(isWritten(mistake));
            Disposer.dispose(dialog.getDisposable());
            dialog = new MetricsConfigurationDialog(getProject(), repository);
        }
    }

    // Only OK and Apply, which save every edited profile, are stopped by a value of a profile that is not shown
    public void testAnInvalidThresholdOfAnotherProfileDoesNotStopTheCopyOfTheOneShown() {
        typeAnInvalidCustomThresholdInTheCopy();
        dialog.profilesDropdown().setSelectedItem(quickHealthCheck);

        assertSize(1, namesAskedToCopy());

        dialog.clickApply();
        assertTrue(isWritten(MetroBundle.message("threshold.invalid.other.profile",
                copy.getMetricInstance(CYCLOMATIC).getMetric().getAbbreviation(), copy.getName())));
    }

    // Presses Duplicate and leaves the question of the name without an answer
    private List<String> namesAskedToCopy() {
        final List<String> asked = new ArrayList<>();
        TestDialogManager.setTestInputDialog(message -> {
            asked.add(message);
            return null;
        });
        try {
            dialog.clickCopyProfile();
        } finally {
            TestDialogManager.setTestInputDialog(null);
        }
        return asked;
    }

    private static String mistakeOn(JComponent component) {
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        final ValidationInfo shown = ComponentValidator.getInstance(component)
                .map(ComponentValidator::getValidationInfo).orElse(null);
        return shown == null ? null : shown.message;
    }

    // In the text over the buttons, where the platform puts what is on no component
    private boolean isWritten(String mistake) {
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        Container top = dialog.thresholdEditor();
        while (top.getParent() != null) {
            top = top.getParent();
        }
        return UIUtil.uiTraverser(top).filter(JLabel.class).toList().stream()
                .anyMatch(label -> label.getText() != null && label.getText().contains(mistake));
    }

    // The copy is of what is seen; the original keeps the edits pending
    public void testCopyingAProfileWithPendingEditsCopiesThemToo() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
        final String name = repository.generateNewProfileName("dialog test copy");
        TestDialogManager.setTestInputDialog(message -> name);
        try {
            dialog.clickCopyProfile();

            final MetricsProfile second = repository.getProfileByName(name);
            assertNotNull(second);
            assertNotSame(copy, second);
            assertEquals(ThresholdSetting.OFF,
                    second.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertEquals(ThresholdSetting.OFF,
                    copy.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertTrue(dialog.isApplyEnabled());

            dialog.doCancelAction();
            assertEquals(ThresholdSetting.INHERIT, repository.getProfileByName(copy.getName())
                    .getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertEquals(ThresholdSetting.OFF, repository.getProfileByName(name)
                    .getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        } finally {
            TestDialogManager.setTestInputDialog(null);
            final MetricsProfile second = repository.getProfileByName(name);
            if (second != null) {
                try {
                    repository.deleteProfile(second);
                } catch (IOException e) {
                    addSuppressedException(e);
                }
            }
        }
    }

    // U2: OK saves the edits of every profile, not only those of the one shown last
    public void testOkSavesTheEditsOfAProfileLeftForAnother() {
        turnOffTheCyclomaticWarningOfTheCopyAndShowTheQuickHealthCheck();

        dialog.doOKAction();

        repository.reloadProfileFromStorage(repository.getProfileByName(copy.getName()));
        final MetricsProfile stored = repository.getProfileByName(copy.getName());
        assertEquals(ThresholdSetting.OFF,
                stored.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    public void testOkReportsAProfileThatCannotBeSavedAndStaysOpen() throws IOException {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
        final File blocker = MetricsProfileRepository.profileFile(copy.getName());
        FileUtil.delete(blocker);
        Files.createDirectories(blocker.toPath());
        Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
        final List<String> shown = new ArrayList<>();
        TestDialogManager.setTestDialog(message -> {
            shown.add(message);
            return Messages.OK;
        }, getTestRootDisposable());
        try {
            dialog.doOKAction();

            assertTrue(shown.toString(), shown.stream().anyMatch(message -> message.contains(copy.getName())));
            assertFalse(dialog.isDisposed());
            assertTrue(dialog.isApplyEnabled());
        } finally {
            FileUtil.delete(blocker);
        }
    }

    public void testDeleteThatFailsIsReportedAndKeepsTheProfile() throws IOException {
        dialog.profilesDropdown().setSelectedItem(copy);
        final File blocker = MetricsProfileRepository.profileFile(copy.getName());
        FileUtil.delete(blocker);
        Files.createDirectories(blocker.toPath());
        Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
        final List<String> shown = new ArrayList<>();
        TestDialogManager.setTestDialog(message -> {
            shown.add(message);
            return Messages.YES;
        }, getTestRootDisposable());
        try {
            dialog.deleteButton().doClick();

            assertEquals(shown.toString(), 2, shown.size());
            assertTrue(shown.toString(), shown.get(1).contains(copy.getName()));
            assertTrue(((DefaultComboBoxModel<?>) dialog.profilesDropdown().getModel()).getIndexOf(copy) >= 0);
            assertTrue(repository.profileExists(copy.getName()));
        } finally {
            FileUtil.delete(blocker);
        }
    }

    // U5: a filter that hides the selected metric leaves no metric bound to the editor
    public void testFilteringOutTheSelectedMetricUnbindsTheEditor() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        final JComboBox<?> mode =
                ThresholdEditorAccess.modeBox(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING);
        assertTrue(mode.isEnabled());

        dialog.filterTree("no metric matches this filter");

        assertNull(dialog.metricsTree().getSelectionPath());
        assertFalse(mode.isEnabled());
    }

    // U5: a custom threshold that is not a number blocks Apply (and OK)
    public void testApplyIsRefusedWhileACustomThresholdIsNotANumber() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "CUSTOM");
        final JTextField field =
                ThresholdEditorAccess.valueField(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING);
        field.setText("12a");

        assertNotNull(dialog.doValidate());
        dialog.clickApply();
        assertTrue(dialog.isApplyEnabled());

        field.setText("12");
        assertNull(dialog.doValidate());
        dialog.clickApply();
        assertFalse(dialog.isApplyEnabled());
    }

    // MTR-44: an error below and a warning above that overlap flag every value, so they block Apply (and OK)
    public void testApplyIsRefusedWhileTheThresholdsContradictEachOther() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.BELOW, ThresholdLevel.ERROR, "CUSTOM");
        final JTextField field =
                ThresholdEditorAccess.valueField(dialog.thresholdEditor(), Side.BELOW, ThresholdLevel.ERROR);
        field.setText("1000");

        final ValidationInfo validation = dialog.doValidate();
        assertNotNull(validation);
        assertEquals(MetroBundle.message("threshold.editor.incoherent.overlap"), validation.message);
        dialog.clickApply();
        assertTrue(dialog.isApplyEnabled());

        field.setText("0");
        assertNull(dialog.doValidate());
        dialog.clickApply();
        assertFalse(dialog.isApplyEnabled());
    }

    private void typeAnInvalidCustomThresholdInTheCopy() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "CUSTOM");
        dialog.clickApply();
        ThresholdEditorAccess.valueField(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING).setText("12a");
    }

    // Item 7a: an invalid text is an edit of the profile
    public void testAnInvalidValueMarksTheProfileModified() {
        dialog.profilesDropdown().setSelectedItem(copy);
        selectMetric(CYCLOMATIC);
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "CUSTOM");
        dialog.clickApply();
        assertFalse(dialog.isApplyEnabled());

        ThresholdEditorAccess.valueField(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING).setText("12a");

        assertTrue(dialog.isApplyEnabled());
    }

    // Item 7b: the message names the profile that holds the invalid text
    public void testAnInvalidValueInAnotherProfileNamesIt() {
        typeAnInvalidCustomThresholdInTheCopy();
        dialog.profilesDropdown().setSelectedItem(quickHealthCheck);

        final ValidationInfo validation = dialog.doValidate();

        assertNotNull(validation);
        assertTrue(validation.message, validation.message.contains(copy.getName()));
        assertTrue(validation.message, validation.message.contains(
                copy.getMetricInstance(CYCLOMATIC).getMetric().getAbbreviation()));
    }

    // D8 (guard): Apply refuses to write while another profile holds an invalid text, and the dialog stays active
    public void testApplyIsRefusedWhenTheInvalidThresholdIsInAnotherProfile() throws IOException {
        typeAnInvalidCustomThresholdInTheCopy();
        final Path file = MetricsProfileRepository.profileFile(copy.getName()).toPath();
        final String saved = Files.readString(file);
        // A valid edit of the copy that a wrong Apply would write
        ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.ERROR, "OFF");
        dialog.profilesDropdown().setSelectedItem(quickHealthCheck);

        dialog.clickApply();

        assertTrue(dialog.isApplyEnabled());
        assertNotNull(dialog.doValidate());
        assertEquals(saved, Files.readString(file));
        assertEquals(ThresholdSetting.OFF,
                copy.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
        assertEquals(new ThresholdSetting.Custom(10),
                copy.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    // Deleting a profile throws away what was typed in it, also an invalid text, which would block OK and Apply
    public void testDeletingAProfileWithAnInvalidThresholdLeavesNothingToBlockOkAndApply() {
        typeAnInvalidCustomThresholdInTheCopy();
        TestDialogManager.setTestDialog(TestDialog.YES, getTestRootDisposable());

        dialog.deleteButton().doClick();

        assertNull(dialog.doValidate());
        dialog.clickApply();
        assertFalse(dialog.isApplyEnabled());
        assertNull(dialog.doValidate());
    }

    // Cancel leaves neither the invalid text nor the modified mark
    public void testCancelLeavesNoInvalidTextNorModifiedMark() {
        typeAnInvalidCustomThresholdInTheCopy();
        dialog.profilesDropdown().setSelectedItem(quickHealthCheck);

        dialog.doCancelAction();

        assertNull(dialog.doValidate());
        // The copy is back as Apply saved it (Custom 10), with no invalid text left
        dialog.profilesDropdown().setSelectedItem(copy);
        assertEquals(new ThresholdSetting.Custom(10),
                copy.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertNull(dialog.doValidate());
    }

    // Cancel with two modified profiles, one of them with an invalid text, leaves both as they were saved
    public void testCancelRestoresTwoModifiedProfilesAndDropsTheInvalidText() throws IOException {
        repository.setSelectedProfile(quickHealthCheck);
        final MetricsProfile second =
                repository.duplicateSelectedProfile(repository.generateNewProfileName("dialog test two"));
        repository.setSelectedProfile(quickHealthCheck);
        dialog.profilesDropdown().addItem(second);
        try {
            typeAnInvalidCustomThresholdInTheCopy();
            dialog.profilesDropdown().setSelectedItem(second);
            selectMetric(CYCLOMATIC);
            ThresholdEditorAccess.selectMode(dialog.thresholdEditor(), Side.ABOVE, ThresholdLevel.WARNING, "OFF");
            dialog.profilesDropdown().setSelectedItem(quickHealthCheck);

            dialog.doCancelAction();

            assertNull(dialog.doValidate());
            assertEquals(new ThresholdSetting.Custom(10), repository.getProfileByName(copy.getName())
                    .getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertEquals(ThresholdSetting.INHERIT, repository.getProfileByName(second.getName())
                    .getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        } finally {
            repository.deleteProfile(repository.getProfileByName(second.getName()));
        }
    }

    public void testTheProfileEditorDescriptionPaneUsesThePlatformHtmlKit() {
        final MetricsConfigurationDialog dialog =
                new MetricsConfigurationDialog(getProject(), MetricsProfileRepository.getInstance());
        try {
            assertFalse(HTMLEditorKit.class == dialog.descriptionPane().getEditorKit().getClass());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // MTR-188: a long question of a prebuilt profile does not widen the dialog: the chooser of profiles takes the width
    // it is given, so the dialog can be made narrower than the size it opens at
    public void testTheDialogCanBeMadeNarrowerThanItsDefaultSize() {
        // The content the dialog was made of: the topmost ancestor of the chooser (a headless dialog has no window)
        Component content = dialog.profilesDropdown();
        while (content.getParent() != null) {
            content = content.getParent();
        }
        final int narrowest = content.getMinimumSize().width;
        assertTrue(narrowest + " >= " + JBUI.scale(640), narrowest < JBUI.scale(640));
        // and the popup is still as wide as the longest profile
        final ComboBoxWithWidePopup<?> chooser = (ComboBoxWithWidePopup<?>) dialog.profilesDropdown();
        assertTrue(chooser.getMinimumPopupWidth() + " <= " + JBUI.scale(400),
                chooser.getMinimumPopupWidth() > JBUI.scale(400));
    }

    // The copy had the name of the built-in profile, whose name is free: two profiles that nothing told apart
    public void testTheNameSuggestedForACopyIsNotThatOfTheOriginal() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Copy of Quick health check", repository.generateCopyName("Quick health check", null));
            assertEquals("a copy of a copy has not the prefix twice", "Copy of Quick health check",
                    repository.generateCopyName("Copy of Quick health check", null));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("Copia de Revisión rápida de salud",
                    repository.generateCopyName("Revisión rápida de salud", null));
            return null;
        });
    }

    // At the size the dialog opens with, the editor of the thresholds shows each value next to its mode, in English and
    // in Spanish: the details were given less width than the editor needs, which left the values out of view
    public void testTheThresholdValuesShowAtTheSizeTheDialogOpensWith() {
        for (final Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                final MetricsConfigurationDialog opened = new MetricsConfigurationDialog(getProject(), repository);
                try {
                    Component content = opened.profilesDropdown();
                    while (content.getParent() != null) {
                        content = content.getParent();
                    }
                    content.setSize(content.getPreferredSize());
                    layOut(content);
                    final JComponent editor = opened.thresholdEditor();
                    for (final Side side : Side.values()) {
                        for (final ThresholdLevel level : ThresholdLevel.values()) {
                            final JTextField value = ThresholdEditorAccess.valueField(
                                    opened.thresholdEditor(), side, level);
                            final Component cell = value.getParent();
                            final String where = locale + " " + side + " " + level + ": the value at "
                                    + value.getBounds() + " in a cell at " + cell.getBounds() + " of an editor of "
                                    + editor.getSize();
                            assertTrue(where, new Rectangle(cell.getSize()).contains(value.getBounds()));
                            assertTrue(where, new Rectangle(editor.getSize()).contains(cell.getBounds()));
                            assertTrue(where, value.getWidth() >= value.getPreferredSize().width);
                        }
                    }
                } finally {
                    Disposer.dispose(opened.getDisposable());
                }
                return null;
            });
        }
    }

    private static void layOut(Component component) {
        component.doLayout();
        if (component instanceof Container container) {
            for (final Component child : container.getComponents()) {
                layOut(child);
            }
        }
    }

    // A profile enables a few of the hundreds of metrics. One that is switched off stays in sight, to switch it on again
    public void testTheTreeCanShowOnlyTheEnabledMetrics() {
        dialog.profilesDropdown().setSelectedItem(copy);
        assertEquals(copy.getMetricInstances(), metricsInTheTree());

        dialog.onlyEnabledBox().doClick();
        final List<MetricInstance> enabled = copy.getMetricInstances().stream().filter(MetricInstance::isEnabled).toList();
        assertEquals(enabled, metricsInTheTree());
        selectMetric(CYCLOMATIC);
        dialog.metricsTree().toggleSelectedNodes();
        assertEquals(enabled, metricsInTheTree());

        // Another profile enables others
        final MetricsProfile design = Profiles.prebuilt("design-smells");
        dialog.profilesDropdown().setSelectedItem(design);
        assertEquals(design.getMetricInstances().stream().filter(MetricInstance::isEnabled).toList(), metricsInTheTree());

        dialog.onlyEnabledBox().doClick();
        assertEquals(design.getMetricInstances(), metricsInTheTree());
    }

    // In the order of the profile, whatever the groups
    private List<MetricInstance> metricsInTheTree() {
        final List<MetricInstance> shown = new ArrayList<>();
        final Enumeration<?> nodes =
                ((DefaultMutableTreeNode) dialog.metricsTree().getModel().getRoot()).preorderEnumeration();
        while (nodes.hasMoreElements()) {
            if (((DefaultMutableTreeNode) nodes.nextElement()).getUserObject() instanceof MetricInstance instance) {
                shown.add(instance);
            }
        }
        final MetricsProfile profile = (MetricsProfile) dialog.profilesDropdown().getSelectedItem();
        shown.sort(Comparator.comparingInt(profile.getMetricInstances()::indexOf));
        return shown;
    }
}
