package stau.metro.ui;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import stau.metro.i18n.StauLocale;
import stau.metro.ui.charts.RankingTable;

import java.util.List;
import java.util.Locale;

/// MTR-111: an empty table or tree says so in the language of the plugin, not in the one of the IDE.
public class EmptyTextsTest extends BasePlatformTestCase {

    public void testAnEmptyTableOrTreeSaysSoInTheLanguageOfThePlugin() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final JBTable table = new JBTable();
            EmptyTexts.install(table);
            assertEquals("Nada que mostrar", table.getEmptyText().getText());
            final Tree tree = new Tree();
            EmptyTexts.install(tree);
            assertEquals("Nada que mostrar", tree.getEmptyText().getText());
            return null;
        });
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final JBTable table = new JBTable();
            EmptyTexts.install(table);
            assertEquals("Nothing to show", table.getEmptyText().getText());
            return null;
        });
    }

    public void testTheRankingOfAChartWithoutRowsSaysSoInTheLanguageOfThePlugin() {
        final RankingTable ranking = StauLocale.withOverride(StauLocale.SPANISH,
                () -> new RankingTable("Elemento", List.of(), List.of(), key -> false));
        assertEquals("Nada que mostrar", ranking.getEmptyText().getText());
    }
}
