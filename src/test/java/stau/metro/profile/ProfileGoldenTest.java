package stau.metro.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.i18n.StauLocale;
import stau.metro.testutil.GoldenFiles;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pins the bytes of a saved profile to golden/profile.xml: enabled and disabled instances, the three threshold modes
 * on the four sides and levels, an unloaded metric and a name with XML special characters.
 */
public class ProfileGoldenTest extends BasePlatformTestCase {

    public void testWrittenProfileMatchesGolden() throws IOException {
        final List<MetricInstance> instances = new ArrayList<>();
        final List<String> ids = List.of("package.a", "method.cloc", "method.iv",
                "interface.iso", "package-recursive.loc", "class.mpc");
        for (int i = 0; i < ids.size(); i++) {
            final String id = ids.get(i);
            final Metric metric = CatalogTestSupport.builtInMetrics().stream()
                    .filter(m -> m.getId().equals(id)).findFirst().orElseThrow();
            final MetricInstance instance = new MetricInstance(metric);
            instance.setEnabled(i % 2 == 0);
            instances.add(instance);
        }
        // every side and level takes inherit, off or custom in turn, with a different phase per instance
        for (int i = 0; i < instances.size(); i++) {
            int n = i;
            for (Side side : Side.values()) {
                for (ThresholdLevel level : ThresholdLevel.values()) {
                    instances.get(i).setThreshold(side, level, switch (n++ % 3) {
                        case 0 -> ThresholdSetting.INHERIT;
                        case 1 -> ThresholdSetting.OFF;
                        default -> new ThresholdSetting.Custom(12.5 + i);
                    });
                }
            }
        }
        final File withUnloaded = File.createTempFile("profile-in", ".xml");
        final File output = File.createTempFile("profile-out", ".xml");
        try {
            // an element whose metric no repository knows is kept as it was read
            final String unloaded = "<METRICS_PROFILE name=\"x\">\n"
                    + "  <METRIC metricId=\"NoSuchMetric\" enabled=\"true\" warnAbove=\"7.0\" errorBelow=\"off\" />\n"
                    + "</METRICS_PROFILE>\n";
            Files.writeString(withUnloaded.toPath(), unloaded, StandardCharsets.UTF_8);
            final MetricsProfile loaded = MetricsProfileXml.read(withUnloaded, id -> null);
            assertNotNull(loaded);
            for (MetricInstance instance : instances) {
                loaded.addMetricInstance(instance);
            }
            loaded.setName("a<b & \"c\" 'd' é");

            StauLocale.withOverride(Locale.ENGLISH, () -> {
                try {
                    MetricsProfileXml.write(loaded, output);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                return null;
            });
            GoldenFiles.check("profile.xml", Files.readString(output.toPath(), StandardCharsets.UTF_8));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            withUnloaded.delete();
            //noinspection ResultOfMethodCallIgnored
            output.delete();
        }
    }
}
