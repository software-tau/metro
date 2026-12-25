package stau.metro.hotspots;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Aggregation;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.testutil.HotSpotFixture;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class SmellTextsTest extends BasePlatformTestCase {

    private static HotSpot hotSpot(String element) {
        return HotSpotFixture.smelly().stream().filter(spot -> spot.element().equals(element)).findFirst()
                .orElseThrow();
    }

    public void testTheNamesFollowTheLanguageOfThePluginAndTheEnglishOnesDoNot() {
        assertEquals("God Class", english(() -> SmellTexts.name(DesignSmell.GOD_CLASS)));
        assertEquals("Clase dios", spanish(() -> SmellTexts.name(DesignSmell.GOD_CLASS)));
        assertEquals("God Class", spanish(() -> SmellTexts.englishName(DesignSmell.GOD_CLASS)));
    }

    public void testTheExplanationHasTheValuesOfTheElement() {
        final HotSpot big = hotSpot("p.Big");
        assertEquals(List.of("God Class: ATFD 12 > 5, WMC 61 ≥ 47, TCC 18.00% < 33.00%"),
                english(() -> SmellTexts.explanations(big.smells())));
        assertEquals(List.of("Clase dios: ATFD 12 > 5, WMC 61 ≥ 47, TCC 18,00\u00A0% < 33,00\u00A0%"),
                spanish(() -> SmellTexts.explanations(big.smells())));
    }

    public void testTheRuleHasItsTwoParts() {
        assertEquals("Intensive Coupling: CINT > 7, CDISP < 50.00%, NBD > 1, or CINT > 5, CDISP < 25.00%, NBD > 1",
                english(() -> SmellTexts.rule(DesignSmell.INTENSIVE_COUPLING)));
    }

    public void testTheCountsAreInTheOrderOfTheSmells() {
        assertEquals("{GOD_CLASS=1, FEATURE_ENVY=2, BRAIN_METHOD=1, DISPERSED_COUPLING=1}",
                SmellTexts.count(HotSpotFixture.smelly()).toString());
        assertEquals(Map.of(), SmellTexts.count(HotSpotFixture.nested()));
    }

    // The details of the Design smells profile state the rules in prose: the same metrics, limits and comparisons
    public void testTheHelpOfTheProfileStatesTheRulesOfTheCode() {
        english(() -> assertHelp(Map.of(DesignSmell.Comparison.ABOVE, " above N", DesignSmell.Comparison.AT_LEAST,
                " N or more", DesignSmell.Comparison.BELOW, " below N", DesignSmell.Comparison.AT_MOST,
                " N or fewer"), "%"));
        spanish(() -> assertHelp(Map.of(DesignSmell.Comparison.ABOVE, " mayor que N", DesignSmell.Comparison.AT_LEAST,
                " N o más", DesignSmell.Comparison.BELOW, " por debajo del N", DesignSmell.Comparison.AT_MOST,
                " N o menos"), " %"));
    }

    private static void assertHelp(Map<DesignSmell.Comparison, String> words, String percent) {
        final String help = MetricHelpBundle.find("profile.design-smells.details");
        assertNotNull(help);
        for (DesignSmell smell : DesignSmell.values()) {
            final String heading = "<b>" + SmellTexts.name(smell) + "</b>: ";
            final int start = help.indexOf(heading);
            assertTrue(heading, start >= 0);
            final String rule = help.substring(start + heading.length(), help.indexOf('.', start));
            for (List<DesignSmell.Condition> alternative : smell.alternatives()) {
                for (DesignSmell.Condition condition : alternative) {
                    final boolean ratio = condition.metric().getAggregation() == Aggregation.RATIO;
                    final String limit = BigDecimal.valueOf(condition.limit()).movePointRight(ratio ? 2 : 0)
                            .stripTrailingZeros().toPlainString() + (ratio ? percent : "");
                    final String expected = words.get(condition.comparison()).replace("N", limit);
                    // "ATFD de la clase mayor que 5", "WMC de 47 o más": some words may go between the two
                    assertTrue(rule + " | " + condition, rule.matches(".*\\b"
                            + Pattern.quote(condition.metric().getAbbreviation())
                            + "[^,]*" + Pattern.quote(expected) + "(?!\\d).*"));
                }
            }
        }
    }

    public void testTheLevelOfEachSmell() {
        assertEquals(List.of(DesignSmell.GOD_CLASS), DesignSmell.of(MetricLevel.CLASS));
        assertEquals(4, DesignSmell.of(MetricLevel.METHOD).size());
        assertEquals(List.of(), DesignSmell.of(MetricLevel.PROJECT));
    }
}
