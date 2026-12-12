package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.xmlb.XmlSerializer;
import org.jdom.Element;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.PluginLanguage;
import stau.metro.profile.MetricsProfile;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Profiles;

// M3: a persistence round trip for the new layout state, pinning it against a future regression.
public class LayoutPersistenceTest extends BasePlatformTestCase {

    public void testSortColumnIdSurvivesAnXmlRoundTrip() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setSortColumnId("method.cc");

        final Element serialized = XmlSerializer.serialize(specification);
        final MetricTableSpecification restored =
                XmlSerializer.deserialize(serialized, MetricTableSpecification.class);

        assertEquals("method.cc", restored.getSortColumnId());
    }

    // MTR-168: a sort by change is saved with the layout; a sort by values writes nothing new, as earlier builds did
    public void testASortByChangeSurvivesAnXmlRoundTrip() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setSort(1, "method.cc", false, "relative_change");

        final Element serialized = XmlSerializer.serialize(specification);
        final MetricTableSpecification restored =
                XmlSerializer.deserialize(serialized, MetricTableSpecification.class);

        assertEquals("relative_change", restored.getSortBy());
        assertEquals("method.cc", restored.getSortColumnId());
        specification.setSort(1, "method.cc", false);
        assertNull(XmlSerializer.serialize(specification).getAttribute("sort_by"));
        specification.setSort(1, "method.cc", false, "change");
        specification.reset();
        assertNull(specification.getSortBy());
    }

    // The layouts saved by earlier builds name the level of each table as Method, FileType...
    public void testTheLayoutKeepsTheLevelNamesOfEarlierBuilds() {
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        specification.getSpecification(MetricLevel.FILE_TYPE).setSortColumnId("filetype.loc");

        final Element serialized = XmlSerializer.serialize(specification);

        assertEquals(1, serialized.getChildren("tables").size());
        final Element table = serialized.getChild("tables").getChild("table");
        assertEquals("FileType", table.getAttributeValue("category"));
        final MetricDisplaySpecification restored =
                XmlSerializer.deserialize(serialized, MetricDisplaySpecification.class);
        assertEquals("filetype.loc", restored.getSpecification(MetricLevel.FILE_TYPE).getSortColumnId());
    }

    // StauMetroConfig has a private constructor (it is an application service): deserializeInto populates the
    // live instance instead of creating a new one.
    public void testGroupMetricsByAspectSurvivesAnXmlRoundTrip() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean original = config.isGroupMetricsByAspect();
        try {
            config.setGroupMetricsByAspect(false);
            final Element serialized = XmlSerializer.serialize(config.getState());

            config.setGroupMetricsByAspect(true);
            XmlSerializer.deserializeInto(config, serialized);

            assertFalse(config.isGroupMetricsByAspect());
        } finally {
            config.setGroupMetricsByAspect(original);
        }
    }

    // Characterization: two windows of the same profile get the very same layout object, also for a prebuilt profile
    // after the plugin language changes.
    public void testTwoWindowsOfTheSameProfileShareTheLayout() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final MetricsProfile quickHealthCheck = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final PluginLanguage originalLanguage = config.getLanguage();
        try {
            assertSame(config.getDisplaySpecification(quickHealthCheck),
                    config.getDisplaySpecification(quickHealthCheck));

            final PluginLanguage other = originalLanguage == PluginLanguage.ES
                    ? PluginLanguage.EN : PluginLanguage.ES;
            final MetricDisplaySpecification before = config.getDisplaySpecification(quickHealthCheck);
            config.setLanguage(other);
            assertSame(before, config.getDisplaySpecification(quickHealthCheck));
        } finally {
            config.setLanguage(originalLanguage);
        }
    }
}
