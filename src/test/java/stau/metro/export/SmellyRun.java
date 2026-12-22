package stau.metro.export;

import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;

/// The values of two design smells for a method of the sample runs of the exporters.
final class SmellyRun {

    private SmellyRun() {
    }

    /// Makes the method a Feature Envy and a Brain Method, with v(G) 12.
    static void postFeatureEnvyAndBrainMethod(MetricsRun run, String method) {
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.ACCESS_TO_FOREIGN_DATA, method, 6);
        methods.postValue(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, method, 1, 10);
        methods.postValue(MethodMetrics.FOREIGN_DATA_PROVIDERS, method, 2);
        methods.postValue(MethodMetrics.LINES_OF_CODE, method, 90);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, method, 12);
        methods.postValue(MethodMetrics.NESTING_DEPTH, method, 4);
        methods.postValue(MethodMetrics.NUM_ACCESSED_VARIABLES, method, 11);
    }
}
