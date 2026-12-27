package stau.metro.update;

import com.intellij.codeInsight.hints.declarative.DeclarativeInlayHintsSettings;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.xmlb.XmlSerializerUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.testutil.Languages;
import stau.metro.testutil.ShownNotifications;

import java.util.List;

/// What the notification of an update says, and when it offers to measure the project.
public class UpdateNoticeTest extends BasePlatformTestCase {

    private static final String VALUES = "Some values are different now, although your code has not changed. "
            + "Comparisons with earlier runs and snapshots can show changes for that reason.";
    private static final String BASELINE = "Some values are different now, and this project accepts values of an earlier "
            + "version. To bring them up to date, measure the whole project and choose Baseline | Update Baseline with "
            + "This Run.";
    private static final String HINTS = "\nThe hints in the editor now appear only near a threshold or beyond it: to "
            + "see them all, turn off Only near or beyond a threshold in their settings.";
    private static final String FEATURES = "New: click a value in the editor to see what adds up to it, open the Map "
            + "tab of the results, and check your changes with Code | Check My Changes.";
    private static final String JAVA_HINTS = "stau.metro.java";

    private AnAction registered;
    private DeclarativeInlayHintsSettings.HintsState hints;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        hints = XmlSerializerUtil.createCopy(DeclarativeInlayHintsSettings.Companion.getInstance().getState());
        registered = ActionManager.getInstance().getAction(UpdateNotice.MEASURE_PROJECT_ACTION);
        if (registered != null) {
            ActionManager.getInstance().unregisterAction(UpdateNotice.MEASURE_PROJECT_ACTION);
        }
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            DeclarativeInlayHintsSettings.Companion.getInstance().loadState(hints);
            if (ActionManager.getInstance().getAction(UpdateNotice.MEASURE_PROJECT_ACTION) != null) {
                ActionManager.getInstance().unregisterAction(UpdateNotice.MEASURE_PROJECT_ACTION);
            }
            if (registered != null) {
                ActionManager.getInstance().registerAction(UpdateNotice.MEASURE_PROJECT_ACTION, registered);
            }
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private static void registerMeasureProject() {
        ActionManager.getInstance().registerAction(UpdateNotice.MEASURE_PROJECT_ACTION,
                new DumbAwareAction("Measure Whole Project") {
                    @Override
                    public void actionPerformed(@NotNull AnActionEvent event) {
                    }
                });
    }

    private static Acceptances acceptedWith(String version) {
        return Acceptances.of(List.of(new Acceptance("method.cyclomatic", "A#m()", 30, null)), version);
    }

    public void testAnUpdateWithoutOtherValuesOnlyLinksToWhatIsNew() {
        registerMeasureProject();
        final Notification notification = UpdateNotice.create(new PluginUpdate("0.2.0", "0.2.1"), acceptedWith("0.1.6"));

        assertEquals("Stau Metro was updated to 0.2.1\n", ShownNotifications.textOf(notification));
        assertEquals(List.of("What's New"), ShownNotifications.actionsOf(notification));
        assertEquals(NotificationType.INFORMATION, notification.getType());
    }

    public void testAProjectWithoutAcceptedValuesIsOnlyToldThatTheyChange() {
        registerMeasureProject();
        final Notification notification = UpdateNotice.create(new PluginUpdate("0.1.6", "0.2.0"), Acceptances.NONE);

        assertEquals("Stau Metro was updated to 0.2.0\n" + FEATURES + "\n" + VALUES + HINTS, ShownNotifications.textOf(notification));
        assertEquals(List.of("What's New", "Configure the Hints..."), ShownNotifications.actionsOf(notification));
    }

    public void testABaselineOfAnEarlierVersionIsMeasuredAgain() {
        registerMeasureProject();
        for (final String version : new String[]{"0.1.6", null}) {
            final Notification notification = UpdateNotice.create(new PluginUpdate("0.1.6", "0.2.0"),
                    acceptedWith(version));

            assertEquals("Stau Metro was updated to 0.2.0\n" + BASELINE + "\n" + FEATURES + HINTS,
                    ShownNotifications.textOf(notification));
            assertEquals(List.of("What's New", "Measure Whole Project", "Configure the Hints..."),
                    ShownNotifications.actionsOf(notification));
        }
    }

    // As when a colleague updated first
    public void testABaselineOfTheNewVersionIsUpToDate() {
        registerMeasureProject();
        final Notification notification = UpdateNotice.create(new PluginUpdate("0.1.6", "0.2.0"), acceptedWith("0.2.0"));

        assertEquals("Stau Metro was updated to 0.2.0\n" + FEATURES + "\n" + VALUES + HINTS, ShownNotifications.textOf(notification));
        assertEquals(List.of("What's New", "Configure the Hints..."), ShownNotifications.actionsOf(notification));
    }

    public void testWithoutTheActionTheSentenceIsEnough() {
        final Notification notification = UpdateNotice.create(new PluginUpdate("0.1.6", "0.2.0"), acceptedWith("0.1.6"));

        assertTrue(ShownNotifications.textOf(notification).endsWith(BASELINE + "\n" + FEATURES + HINTS));
        assertEquals(List.of("What's New", "Configure the Hints..."), ShownNotifications.actionsOf(notification));
    }

    // Only for who had them everywhere, and still has the option that leaves some out
    public void testTheHintsAreOnlyMentionedWhenThereAreFewer() {
        final PluginUpdate update = new PluginUpdate("0.1.6", "0.2.0");
        final DeclarativeInlayHintsSettings settings = DeclarativeInlayHintsSettings.Companion.getInstance();
        assertTrue(ShownNotifications.textOf(UpdateNotice.create(update, Acceptances.NONE)).endsWith(HINTS));
        assertFalse(ShownNotifications.textOf(UpdateNotice.create(new PluginUpdate("0.2.0", "0.3.0"), Acceptances.NONE))
                .contains("hints"));

        settings.setProviderEnabled(JAVA_HINTS, false);
        assertFalse(ShownNotifications.textOf(UpdateNotice.create(update, Acceptances.NONE)).contains("hints"));
        settings.setProviderEnabled(JAVA_HINTS, true);
        settings.setOptionEnabled("skip-far-from-thresholds", JAVA_HINTS, false);
        assertFalse(ShownNotifications.textOf(UpdateNotice.create(update, Acceptances.NONE)).contains("hints"));
        settings.setOptionEnabled("skip-far-from-thresholds", JAVA_HINTS, true);
        settings.setOptionEnabled("only-beyond-thresholds", JAVA_HINTS, true);
        final Notification notification = UpdateNotice.create(update, Acceptances.NONE);
        assertFalse(ShownNotifications.textOf(notification).contains("hints"));
        assertEquals(List.of("What's New"), ShownNotifications.actionsOf(notification));
    }

    // The settings of the hints name the option in the language of the IDE, which is English in the tests
    public void testInSpanish() {
        Languages.spanish(() -> assertEquals("""
                Stau Metro se ha actualizado a la versión 0.2.0
                Novedades: haz clic en un valor del editor para ver de dónde sale, abre la pestaña Mapa de los \
                resultados y revisa tus cambios con Code | Comprobar mis cambios.
                Algunos valores son distintos ahora, aunque tu código no haya cambiado. Por eso, las comparaciones \
                con ejecuciones e instantáneas anteriores pueden mostrar cambios.
                Las indicaciones del editor aparecen ahora solo cerca de un umbral o fuera de él: para verlas todas, \
                desactiva Only near or beyond a threshold en sus ajustes.""", ShownNotifications.textOf(
                UpdateNotice.create(new PluginUpdate("0.1.6", "0.2.0"), Acceptances.NONE))));
    }
}
