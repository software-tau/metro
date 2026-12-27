package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.InplaceButton;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.UIUtil;
import stau.metro.testutil.Tooltips;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The notices above the results: one at a time, the most important first, and each a line when it fits.
public class NoticeStripTest extends BasePlatformTestCase {

    private final NoticeStack stack = new NoticeStack();

    private NoticeStrip strip(String... lines) {
        final NoticeStrip strip = new NoticeStrip();
        stack.add(strip);
        if (lines.length > 0) {
            strip.say(false, List.of(lines));
        }
        return strip;
    }

    private static List<Boolean> visible(NoticeStrip... strips) {
        return Stream.of(strips).map(JComponent::isVisible).toList();
    }

    private static void press(JComponent focused, int key) {
        focused.getActionForKeyStroke(KeyStroke.getKeyStroke(key, 0))
                .actionPerformed(new ActionEvent(focused, ActionEvent.ACTION_PERFORMED, null));
    }

    // Two notices left a single row of hot spots at the usual height of the tool window
    public void testOnlyTheFirstThatHasSomethingToSayIsShown() {
        english(() -> {
            final NoticeStrip silent = strip();
            final NoticeStrip first = strip("The first");
            final NoticeStrip second = strip("The second");
            final NoticeStrip third = strip("The third", "and its other line");

            assertEquals(List.of(false, true, false, false), visible(silent, first, second, third));
            assertTrue(first.othersLink().isVisible());
            assertEquals("2 more", first.othersLink().getText());
            assertEquals("The second\nThe third\nand its other line",
                    Tooltips.shown(first.othersLink().getToolTipText()));

            first.othersLink().doClick();
            assertEquals(List.of(false, true, true, true), visible(silent, first, second, third));
            assertEquals("Show Less", first.othersLink().getText());
            assertFalse("only the first one counts them", second.othersLink().isVisible());

            first.othersLink().doClick();
            assertEquals(List.of(false, true, false, false), visible(silent, first, second, third));
        });
    }

    public void testTheCountOfTheOthersIsInTheLanguageOfThePlugin() {
        spanish(() -> {
            final NoticeStrip first = strip("Uno");
            strip("Otro");
            assertEquals("1 más", first.othersLink().getText());
            first.othersLink().doClick();
            assertEquals("Mostrar menos", first.othersLink().getText());
        });
    }

    public void testTheNextOneIsShownWhenTheFirstHasNothingToSay() {
        english(() -> {
            final NoticeStrip first = strip("The first");
            final NoticeStrip second = strip("The second");
            first.othersLink().doClick();

            first.beSilent();
            assertEquals(List.of(false, true), visible(first, second));
            assertFalse(second.othersLink().isVisible());

            first.say(false, List.of("The first again"));
            assertEquals("one at a time again", List.of(true, false), visible(first, second));
        });
    }

    // A warning is not left out of sight as if it were one more thing to know
    public void testTheCountOfTheOthersSaysThatOneIsAWarning() {
        english(() -> {
            final NoticeStrip first = strip("The first");
            final NoticeStrip second = strip("The second");
            assertNull(first.othersLink().getIcon());

            second.say(true, List.of("A warning"));
            assertSame(AllIcons.General.Warning, first.othersLink().getIcon());
        });
    }

    // Those of the Summary say nothing of the table of a level
    public void testANoticeOutOfSightDoesNotCount() {
        english(() -> {
            final boolean[] selected = {true};
            final NoticeStrip ofView = strip("Of the view");
            final NoticeStrip ofSummary = new NoticeStrip();
            stack.add(ofSummary, () -> selected[0]);
            ofSummary.say(false, List.of("Of the Summary"));
            assertEquals("1 more", ofView.othersLink().getText());
            assertTrue(ofView.othersLink().isVisible());

            selected[0] = false;
            stack.arrange();
            assertFalse(ofView.othersLink().isVisible());
            ofView.beSilent();
            assertEquals(List.of(false, false), visible(ofView, ofSummary));

            selected[0] = true;
            stack.arrange();
            assertEquals(List.of(false, true), visible(ofView, ofSummary));
        });
    }

    // Its links are after the text, in the same line, while they fit
    public void testItIsOneLineWhenItFits() {
        final NoticeStrip strip = strip("Results compared with the baseline");
        strip.addLink(() -> { }).setText("Show Only Changes");
        strip.addLink(() -> { }).setText("Remove Comparison");
        final int oneLine = heightAt(strip, 900);

        assertTrue(oneLine + " of " + strip.links().getFirst().getPreferredSize().height,
                oneLine < 2 * strip.links().getFirst().getPreferredSize().height + 8);
        assertTrue("the links go below", heightAt(strip, 260) > oneLine);
    }

    private static int heightAt(NoticeStrip strip, int width) {
        // The height follows the width from the second layout
        for (int i = 0; i < 3; i++) {
            strip.setSize(width, 200);
            strip.doLayout();
            Stream.of(strip.getComponents()).forEach(Component::doLayout);
        }
        return strip.getPreferredSize().height;
    }

    public void testEverythingInItWorksWithTheKeyboard() {
        english(() -> {
            final List<String> done = new ArrayList<>();
            final NoticeStrip first = strip("The first");
            final NoticeStrip second = strip("The second");
            final ActionLink link = first.addLink(() -> done.add("link"));
            first.setClose(() -> done.add("close"));

            press(link, KeyEvent.VK_ENTER);
            final InplaceButton close = first.closeButton();
            assertNotNull(close);
            assertTrue(close.isFocusable());
            press(close, KeyEvent.VK_ENTER);
            press(close, KeyEvent.VK_SPACE);
            assertEquals(List.of("link", "close", "close"), done);

            press(first.othersLink(), KeyEvent.VK_ENTER);
            assertTrue(second.isVisible());
        });
    }

    // What it says may have the name of a branch or a file
    public void testItsTextIsShownAsItIs() {
        final NoticeStrip strip = strip("Compared with <b>main</b>");
        assertEquals(List.of("Compared with <b>main</b>"), strip.lines());
        final String shown = UIUtil.findComponentsOfType(strip, WrappingText.class).getFirst()
                .getText();
        assertTrue(shown, shown.contains("&lt;b&gt;main&lt;/b&gt;"));
    }
}
