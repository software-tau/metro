package stau.metro.ui.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.AspectSelection;
import stau.metro.catalog.QualityAspect;
import stau.metro.core.MetricLevel;
import stau.metro.testutil.TestMetric;
import stau.metro.i18n.LevelNames;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;

import java.util.ArrayList;
import java.util.List;

public class MetricTreeBuilderTest extends BasePlatformTestCase {

    private final MetricInstance cc = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);        // Complexity
    private final MetricInstance loc = new MetricInstance(MethodMetrics.LINES_OF_CODE);          // Size
    private final MetricInstance javadoc = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED); // Doc.
    private final MetricInstance outside =
            new MetricInstance(TestMetric.outsideCatalog(MetricLevel.METHOD));          // Other

    private static List<MetricTreeGroup> groups(MetricTreeNode root) {
        final List<MetricTreeGroup> groups = new ArrayList<>();
        for (int i = 0; i < root.getChildCount(); i++) {
            groups.add((MetricTreeGroup) ((MetricTreeNode) root.getChildAt(i)).getUserObject());
        }
        return groups;
    }

    private static List<Object> leaves(MetricTreeNode root, int group) {
        final MetricTreeNode node = (MetricTreeNode) root.getChildAt(group);
        final List<Object> leaves = new ArrayList<>();
        for (int i = 0; i < node.getChildCount(); i++) {
            leaves.add(((MetricTreeNode) node.getChildAt(i)).getUserObject());
        }
        return leaves;
    }

    public void testByLevelKeepsTheGroupsOfBefore() {
        final MetricTreeNode root = MetricTreeBuilder.build(List.of(cc, javadoc, loc), false, metric -> true);

        assertEquals(List.of(
                new MetricTreeGroup(LevelNames.longName(MetricLevel.METHOD), null),
                new MetricTreeGroup(LevelNames.longName(MetricLevel.CLASS), null)),
                groups(root));
        assertEquals(List.of(cc, loc), leaves(root, 0));
    }

    public void testByAspectGroupsInAspectOrderWithOtherLast() {
        final MetricTreeNode root = MetricTreeBuilder.build(List.of(outside, cc, javadoc, loc), true, metric -> true);

        assertEquals(List.of(AspectSelection.of(QualityAspect.SIZE), AspectSelection.of(QualityAspect.COMPLEXITY),
                        AspectSelection.of(QualityAspect.DOCUMENTATION), AspectSelection.of(null)),
                groups(root).stream().map(MetricTreeGroup::aspect).toList());
        assertEquals(QualityAspect.SIZE.displayName(), groups(root).get(0).label());
        assertEquals(List.of(outside), leaves(root, 3));
    }

    public void testTheFilterDropsTheGroupsWithoutAcceptedMetrics() {
        final MetricTreeNode root =
                MetricTreeBuilder.build(List.of(cc, loc), true, metric -> metric == cc.getMetric());

        assertEquals(List.of(AspectSelection.of(QualityAspect.COMPLEXITY)),
                groups(root).stream().map(MetricTreeGroup::aspect).toList());
    }

    public void testLeavesKeepTheEnabledStateOfTheirMetric() {
        cc.setEnabled(true);    // a new MetricInstance starts disabled
        loc.setEnabled(false);

        final MetricTreeNode root = MetricTreeBuilder.build(List.of(cc, loc), true, metric -> true);

        assertFalse(((MetricTreeNode) root.getChildAt(0).getChildAt(0)).enabled);
        assertTrue(((MetricTreeNode) root.getChildAt(1).getChildAt(0)).enabled);
    }
}
