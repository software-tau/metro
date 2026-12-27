package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.JBPanel;

import javax.swing.JButton;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import javax.swing.plaf.UIResource;
import java.util.stream.Stream;

/// The button that lists the hidden tabs is there only while some tab is hidden.
public class ResultsTabsTest extends BasePlatformTestCase {

    private static ResultsTabs tabs(int width, String... titles) {
        final ResultsTabs tabs = new ResultsTabs();
        for (final String title : titles) {
            tabs.addTab(title, new JBPanel<>());
        }
        tabs.setSize(width, 200);
        // As in a window: to look for the place of a tab while it is laid out lays it out again
        tabs.addNotify();
        tabs.validate();
        return tabs;
    }

    private static boolean hasButton(JTabbedPane tabs) {
        return Stream.of(tabs.getComponents()).filter(JButton.class::isInstance).filter(UIResource.class::isInstance)
                .anyMatch(button -> button.getWidth() > 0);
    }

    public void testTheButtonOfTheHiddenTabsIsThereOnlyWhenSomeIsHidden() {
        final String[] titles = {"Summary", "Map", "Methods", "Classes", "Interfaces", "Packages", "Modules"};
        final ResultsTabs tabs = tabs(1600, titles);
        assertFalse(hasButton(tabs));
        for (int i = 0; i < titles.length; i++) {
            assertNotNull(titles[i], tabs.getBoundsAt(i));
        }

        // The look and feel of the tests may have no button: what matters is that nothing takes it away when it does
        final boolean narrow = hasButton(tabs(160, titles));
        final JTabbedPane plain = new JTabbedPane(SwingConstants.TOP,
                JTabbedPane.SCROLL_TAB_LAYOUT);
        for (final String title : titles) {
            plain.addTab(title, new JBPanel<>());
        }
        plain.setSize(160, 200);
        plain.doLayout();
        assertEquals(hasButton(plain), narrow);
    }
}
