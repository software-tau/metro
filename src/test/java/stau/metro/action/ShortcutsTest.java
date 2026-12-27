package stau.metro.action;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.keymap.Keymap;
import com.intellij.openapi.keymap.ex.KeymapManagerEx;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import javax.swing.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The actions of the plugin are in the menus and have shortcuts that do not take the ones of the IDE.
public class ShortcutsTest extends BasePlatformTestCase {

    private static final String PREFIX = "alt shift 9";

    // The action ids, and the keystroke that follows the prefix of the chord
    private static final Map<String, String> SHORTCUTS = Map.ofEntries(
            Map.entry("StauMetro.CalculateMetrics", "C"),
            Map.entry("StauMetro.MeasureProject", "M"),
            Map.entry("StauMetro.CheckMyChanges", "K"),
            Map.entry("StauMetro.ShowWhatAddsUp", "W"),
            Map.entry("StauMetro.Recalculate", "R"),
            Map.entry("StauMetro.RecalculateAndCompare", "D"),
            Map.entry("StauMetro.CompareWithSnapshot", "S"),
            Map.entry("StauMetro.CompareWithPrevious", "P"),
            Map.entry("StauMetro.ExportResults", "E"),
            Map.entry("StauMetro.ShowCharts", "G"),
            Map.entry("StauMetro.RepeatLastCalculation", "L"),
            Map.entry("StauMetro.NextHotSpot", "N"),
            Map.entry("StauMetro.PreviousHotSpot", "shift N"));

    public void testCalculateRecalculateCompareAndExportHaveAShortcutInTheDefaultKeymap() {
        final Keymap keymap = KeymapManagerEx.getInstanceEx().getKeymap("$default");
        assertNotNull(keymap);
        for (final Map.Entry<String, String> entry : SHORTCUTS.entrySet()) {
            assertChord(keymap, entry.getKey(), entry.getValue());
        }
    }

    // The keymaps of macOS and of the Linux desktops inherit from the default one; the Control of the default keymap
    // is the Command key on macOS
    public void testEveryKeymapOfThePlatformGivesTheShortcutsToTheActions() {
        final Set<String> names = new HashSet<>();
        for (final Keymap keymap : KeymapManagerEx.getInstanceEx().getAllKeymaps()) {
            names.add(keymap.getName());
            for (final Map.Entry<String, String> entry : SHORTCUTS.entrySet()) {
                assertChord(keymap, entry.getKey(), entry.getValue());
            }
        }
        assertTrue(names.toString(), names.containsAll(List.of("$default", "Mac OS X 10.5+", "Default for XWin")));
    }

    // Neither the chords nor their first stroke may take a shortcut of the IDE, in any keymap it ships with
    public void testShortcutsDoNotClashWithThoseOfTheIde() {
        int checked = 0;
        for (final Keymap keymap : KeymapManagerEx.getInstanceEx().getAllKeymaps()) {
            final KeyStroke first = firstStroke(keymap, "StauMetro.CalculateMetrics");
            final List<String> others = new ArrayList<>();
            for (final String id : keymap.getActionIds()) {
                for (final Shortcut shortcut : keymap.getShortcuts(id)) {
                    checked++;
                    if (shortcut instanceof KeyboardShortcut keyboard && !SHORTCUTS.containsKey(id)
                            && first.equals(keyboard.getFirstKeyStroke())) {
                        others.add(id + " " + keyboard);
                    }
                }
            }
            assertEquals(keymap.getName() + ": other actions starting with " + first, List.of(), others);
        }
        assertTrue("Shortcuts checked: " + checked, checked > 1000);
    }

    public void testEveryActionCanBeFoundByItsIdAndHasText() {
        for (final String id : SHORTCUTS.keySet()) {
            final AnAction action = ActionManager.getInstance().getAction(id);
            assertNotNull(id, action);
            assertNotNull(id, action.getTemplatePresentation().getText());
        }
    }

    public void testCalculateMetricsIsInTheCodeMenuAndInTheContextMenuOfTheProjectTree() {
        assertTrue(contains("InspectCodeGroup", "StauMetro.CalculateMetrics"));
        assertTrue(contains("ProjectViewPopupMenu", "StauMetro.CalculateMetrics"));
    }

    // They act on what is selected in the tree, so they are in no other menu
    public void testExcludingCodeIsOnlyInTheContextMenuOfTheProjectTree() {
        for (String action : List.of("StauMetro.ExcludeFromMetrics", "StauMetro.IncludeInMetrics")) {
            assertTrue(action, contains("ProjectViewPopupMenu", action));
            assertFalse(action, contains("InspectCodeGroup", action));
            assertFalse(action, contains("StauMetro.Actions", action));
        }
    }

    // The keymaps of macOS turn the Control of the default keymap into Command, so either is right
    private static void assertChord(Keymap keymap, String actionId, String second) {
        final List<Shortcut> shortcuts = keyboardShortcuts(keymap, actionId);
        final String where = keymap.getName() + ": " + actionId + " " + shortcuts;
        assertEquals(where, 1, shortcuts.size());
        final KeyboardShortcut chord = (KeyboardShortcut) shortcuts.get(0);
        assertTrue(where, List.of(KeyStroke.getKeyStroke("control " + PREFIX), KeyStroke.getKeyStroke("meta " + PREFIX))
                .contains(chord.getFirstKeyStroke()));
        assertEquals(where, KeyStroke.getKeyStroke(second), chord.getSecondKeyStroke());
    }

    private static KeyStroke firstStroke(Keymap keymap, String actionId) {
        return ((KeyboardShortcut) keyboardShortcuts(keymap, actionId).get(0)).getFirstKeyStroke();
    }

    private static List<Shortcut> keyboardShortcuts(Keymap keymap, String actionId) {
        final List<Shortcut> result = new ArrayList<>();
        for (final Shortcut shortcut : keymap.getShortcuts(actionId)) {
            if (shortcut instanceof KeyboardShortcut) {
                result.add(shortcut);
            }
        }
        return result;
    }

    private static boolean contains(String groupId, String actionId) {
        final AnAction group = ActionManager.getInstance().getAction(groupId);
        assertTrue(groupId, group instanceof ActionGroup);
        return contains((ActionGroup) group, ActionManager.getInstance().getAction(actionId), new HashSet<>());
    }

    private static boolean contains(ActionGroup group, AnAction wanted, Set<ActionGroup> seen) {
        if (!seen.add(group)) {
            return false;
        }
        for (final AnAction child : group.getChildren(null)) {
            if (child == wanted || child instanceof ActionGroup nested && contains(nested, wanted, seen)) {
                return true;
            }
        }
        return false;
    }
}
