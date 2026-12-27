package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.RunningScopes;
import stau.metro.testutil.Languages;
import stau.metro.testutil.Profiles;
import stau.metro.ui.WrappingLabel;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Rectangle;
import java.util.List;
import java.util.stream.Stream;

/// What the tool window offers before the first calculation.
public class EmptyResultsPanelTest extends BasePlatformTestCase {

    private @NotNull EmptyResultsPanel panel() {
        final EmptyResultsPanel panel = new EmptyResultsPanel(getProject(), getTestRootDisposable());
        panel.setSize(900, 260);
        layOut(panel);
        return panel;
    }

    private static void layOut(JComponent component) {
        UIUtil.uiTraverser(component).forEach(each -> each.doLayout());
    }

    // The texts of the panel, from top to bottom
    private static List<String> texts(EmptyResultsPanel panel) {
        return UIUtil.uiTraverser(panel).filter(JComponent.class).toList().stream().flatMap(each -> switch (each) {
            case WrappingLabel label -> Stream.of(label.getPlainText());
            case JLabel label -> Stream.of(label.getText());
            case AbstractButton button -> Stream.of(button.getText());
            default -> Stream.<String>of();
        }).toList();
    }

    public void testItOffersToMeasureTheProjectAndSaysWithWhat() {
        Profiles.withSelected(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK), () -> {
            assertEquals(List.of("See Where Your Code Is Hard to Maintain",
                    "Stau Metro measures your Java and Kotlin code (size, complexity, coupling and more) and shows "
                            + "where it goes beyond a threshold.",
                    "Measure Whole Project", "Choose What to Measure...",
                    "Tests included. Uses the profile 'Quick health check': How healthy is my code overall?",
                    "Open the Stau Metro help", "Open the Stau Metro settings"),
                    Languages.english(() -> texts(panel())));
            final List<String> spanish = Languages.spanish(() -> texts(panel()));
            assertContainsElements(spanish, "Medir todo el proyecto", "Elegir qué medir...",
                    "Abrir la ayuda de Stau Metro", "Abrir los ajustes de Stau Metro");
        });
    }

    public void testItFollowsTheSelectedProfile() throws Exception {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile before = repository.getSelectedProfile();
        final MetricsProfile own = repository.createEmptyProfile("Ours");
        try {
            Languages.english(() -> {
                final EmptyResultsPanel panel = panel();
                repository.setSelectedProfile(own);
                assertContainsElements(texts(panel),
                        "Tests included. Uses the metrics and thresholds of the profile 'Ours (IDE)'");
            });
        } finally {
            repository.setSelectedProfile(before);
            repository.deleteProfile(own);
        }
    }

    public void testWhileSomethingIsMeasuredItSaysSoInsteadOfOfferingIt() {
        Languages.english(() -> {
            final EmptyResultsPanel panel = panel();
            final AnalysisScope scope = new AnalysisScope(getProject());
            assertTrue(RunningScopes.getInstance(getProject()).claim(scope));
            try {
                assertContainsElements(texts(panel), "Measuring... The results open here.");
                assertDoesntContain(texts(panel), "Measure Whole Project", "Choose What to Measure...");
            } finally {
                RunningScopes.getInstance(getProject()).release(scope);
            }
            assertContainsElements(texts(panel), "Measure Whole Project", "Choose What to Measure...");
        });
    }

    // Docked at a side the tool window is narrow: the texts wrap within it, and the button stays in view
    public void testItFitsANarrowToolWindow() {
        final EmptyResultsPanel panel = panel();
        for (final int width : new int[]{900, 300, 220}) {
            panel.setSize(width, 500);
            for (int pass = 0; pass < 3; pass++) {
                layOut(panel);
            }
            final JComponent column = (JComponent) panel.getComponent(0);
            assertTrue(width + ": " + column.getBounds(),
                    column.getX() >= 0 && column.getX() + column.getWidth() <= width && column.getY() >= 0);
            final Rectangle button = SwingUtilities.convertRectangle(
                    panel.getMeasureButton().getParent(), panel.getMeasureButton().getBounds(), panel);
            assertTrue(width + ": " + button, new Rectangle(0, 0, width, 500).contains(button));
        }
    }
}
