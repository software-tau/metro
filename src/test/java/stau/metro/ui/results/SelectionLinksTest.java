package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.UIUtil;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.testutil.HotSpotFixture;

import javax.swing.Box;
import javax.swing.KeyStroke;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// What can be done with the selected hot spot, beside the filters of the Summary.
public class SelectionLinksTest extends BasePlatformTestCase {

    private final List<String> done = new ArrayList<>();
    private HotSpotTable table;

    private SelectionLinks links(int width) {
        final HotSpotTable table = new HotSpotTable((level, element) -> null, (level, element) -> true, null,
                (element, crossing) -> done.add("explain " + element));
        table.setPromptItems(hotSpot -> List.of(item("prompt", hotSpot)));
        table.show(HotSpotGroups.group(HotSpotFixture.nested(), HotSpotFixture.TYPES), false);
        this.table = table;
        final SelectionLinks links = new SelectionLinks(table);
        links.setSize(width, links.getPreferredSize().height);
        return links;
    }

    private AnAction item(String name, HotSpot hotSpot) {
        return DumbAwareAction.create(name, event -> done.add(name + " " + hotSpot.element()));
    }

    private void select(int row) {
        table.setRowSelectionInterval(row, row);
        UIUtil.dispatchAllInvocationEvents();
    }

    private static List<String> texts(SelectionLinks links) {
        return links.itemLinks().stream().map(ActionLink::getText).toList();
    }

    public void testWithoutASelectionItSaysHowToOpenTheCodeAndTheMenu() {
        english(() -> {
            final SelectionLinks links = links(600);
            assertTrue(links.hint().isVisible());
            assertEquals("Double-click opens the code · right-click for more", links.hint().getText());
            assertFalse(links.menuLink().isVisible());
            assertEquals(List.of(), texts(links));

            final JBLabel narrow = links(200).hint();
            assertTrue(narrow.isVisible());
            assertEquals("Right-click for more", narrow.getText());
            assertFalse("a text that is cut says nothing", links(60).hint().isVisible());
        });
        spanish(() -> assertEquals("Doble clic abre el código · clic derecho para más", links(600).hint().getText()));
    }

    public void testTheLinksAreOfTheSelectedRow() {
        english(() -> {
            final SelectionLinks links = links(600);
            select(1);
            assertFalse(links.hint().isVisible());
            assertEquals("Actions", links.menuLink().getText());
            assertTrue(links.menuLink().isVisible());
            assertTrue(texts(links).toString(), texts(links).contains("Copy as AI Prompt"));

            links.itemLinks().getLast().doClick();
            assertEquals(List.of("prompt p.Big"), done);

            select(0);   // p.Util, there only for its methods
            assertEquals(List.of(), texts(links));
            assertTrue(links.menuLink().isVisible());

            table.clearSelection();
            UIUtil.dispatchAllInvocationEvents();
            assertTrue(links.hint().isVisible());
            assertEquals(List.of(), texts(links));
        });
    }

    // The menu has them all, so it is the one that stays
    public void testInANarrowWindowOnlyTheMenuStays() {
        english(() -> {
            final SelectionLinks links = links(600);
            select(1);
            final int all = links.itemLinks().size();
            assertTrue(all > 0);

            links.setSize(links.getPreferredSize());
            assertEquals(List.of(), texts(links));
            assertTrue(links.menuLink().isVisible());
            links.doLayout();
            assertTrue(links.menuLink().getX() >= 0);

            links.setSize(600, links.getHeight());
            assertEquals(all, links.itemLinks().size());
        });
    }

    // They are there to help, not to take a row from the hot spots
    public void testTheyNeverTakeALineOfTheirOwn() {
        english(() -> {
            final SelectionLinks links = links(600);
            select(1);
            for (int width = 200; width < 700; width += 7) {
                final WrappingRow without = new WrappingRow();
                final WrappingRow with = new WrappingRow();
                for (final WrappingRow row : List.of(without, with)) {
                    row.add(Box.createRigidArea(new Dimension(180, 20)));
                    row.add(Box.createRigidArea(new Dimension(160, 20)));
                }
                with.addFilling(links);
                with.setSize(width, 100);
                with.doLayout();
                assertEquals(String.valueOf(width), without.countRows(width), with.countRows(width));
                assertEquals(String.valueOf(width), links.menuLink().isVisible(),
                        links.getWidth() >= links.getPreferredSize().width);
                assertTrue(String.valueOf(width), links.getX() + links.getWidth() <= width);
            }
        });
    }

    // To go through the rows moves nothing above them
    public void testItsSizeDoesNotDependOnTheSelection() {
        english(() -> {
            final SelectionLinks links = links(600);
            final var before = links.getPreferredSize();
            select(1);
            assertEquals(before, links.getPreferredSize());
        });
    }

    public void testTheLinksWorkWithTheKeyboard() {
        english(() -> {
            final SelectionLinks links = links(600);
            select(1);
            for (final ActionLink link : links.itemLinks()) {
                assertTrue(link.getText(), link.isFocusable());
            }
            final ActionLink last = links.itemLinks().getLast();
            last.getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0))
                    .actionPerformed(new ActionEvent(last, ActionEvent.ACTION_PERFORMED, null));
            assertEquals(1, done.size());
            assertNotNull(links.menuLink().getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)));
        });
    }
}
