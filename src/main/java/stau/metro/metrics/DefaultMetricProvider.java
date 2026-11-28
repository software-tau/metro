package stau.metro.metrics;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.QuickHealthCheckProfile;

import java.util.ArrayList;
import java.util.List;

public class DefaultMetricProvider implements MetricProvider {

    private static PrebuiltMetricProfile createCodeSizeProfile() {
        return PrebuiltMetricProfile.of("lines-of-code",
                FileTypeMetrics.COMMENT_LINES_OF_CODE, ModuleMetrics.COMMENT_LINES_OF_CODE,
                ProjectMetrics.COMMENT_LINES_OF_CODE, FileTypeMetrics.LINES_OF_CODE, ModuleMetrics.LINES_OF_CODE,
                ProjectMetrics.LINES_OF_CODE, ModuleMetrics.LINES_OF_HTML, ProjectMetrics.LINES_OF_HTML,
                ModuleMetrics.LINES_OF_PRODUCT_CODE, ProjectMetrics.LINES_OF_PRODUCT_CODE,
                ModuleMetrics.LINES_OF_TEST_CODE, ProjectMetrics.LINES_OF_TEST_CODE, ModuleMetrics.LINES_OF_XML,
                ProjectMetrics.LINES_OF_XML, FileTypeMetrics.NON_COMMENT_LINES_OF_CODE,
                ModuleMetrics.SOURCE_LINES_OF_CODE, ModuleMetrics.SOURCE_LINES_OF_CODE_PRODUCT,
                ProjectMetrics.SOURCE_LINES_OF_CODE_PRODUCT, ProjectMetrics.SOURCE_LINES_OF_CODE,
                ModuleMetrics.SOURCE_LINES_OF_CODE_TEST, ProjectMetrics.SOURCE_LINES_OF_CODE_TEST);
    }

    private static PrebuiltMetricProfile createFileCountProfile() {
        return PrebuiltMetricProfile.of("file-count",
                FileTypeMetrics.NUM_FILES, ModuleMetrics.NUM_FILES, ProjectMetrics.NUM_FILES,
                ModuleMetrics.NUM_HTML_FILES, ProjectMetrics.NUM_HTML_FILES, ProjectMetrics.NUM_MODULES_IN_PROJECT,
                ModuleMetrics.NUM_XML_FILES, ProjectMetrics.NUM_XML_FILES);
    }

    @NotNull
    @Override
    public List<Metric> getMetrics() {
        final List<Metric> metrics = new ArrayList<>(39);
        metrics.addAll(FileTypeMetrics.ALL);
        metrics.addAll(ModuleMetrics.GENERAL);
        metrics.addAll(ProjectMetrics.GENERAL);
        return metrics;
    }

    @NotNull
    @Override
    public List<PrebuiltMetricProfile> getPrebuiltProfiles() {
        return List.of(
                QuickHealthCheckProfile.create(getMetrics()),
                createCodeSizeProfile(),
                createFileCountProfile());
    }
}
