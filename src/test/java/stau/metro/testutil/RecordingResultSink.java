package stau.metro.testutil;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.util.ClassUtil;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Records every posted value keyed by a readable name: the class qualified name, {@code Class.method}, the package
 * name, the module name, the file type name or {@code project}. Ratios are stored as numerator / denominator.
 */
public class RecordingResultSink implements ResultSink {

    private final Map<String, Double> values = new LinkedHashMap<>();

    public Map<String, Double> getValues() {
        return values;
    }

    private static String className(PsiClass aClass) {
        if (aClass == null) {
            return "<none>";
        }
        final String name = aClass.getQualifiedName();
        if (name != null) {
            return name;
        }
        final StringBuilder binaryName = new StringBuilder();
        ClassUtil.formatClassName(aClass, binaryName);
        return binaryName.toString();
    }

    private static String methodName(PsiMethod method) {
        return className(method.getContainingClass()) + '.' + method.getName();
    }

    private static String packageName(PsiPackage aPackage) {
        final String name = aPackage.getQualifiedName();
        return name.isEmpty() ? "<default>" : name;
    }

    private static double ratio(double numerator, double denominator) {
        return denominator == 0.0 ? Double.NaN : numerator / denominator;
    }

    @Override
    public void record(Metric metric, Object element, double value) {
        final MetricLevel level = metric.getLevel();
        if (!level.elementType().isInstance(element)) {
            throw new IllegalArgumentException(metric.getId() + " is a " + level + " metric: expected a "
                    + level.elementType().getSimpleName() + ", got " + element.getClass().getName());
        }
        values.put(name(element), value);
    }

    @Override
    public void record(Metric metric, Object element, double numerator, double denominator) {
        record(metric, element, ratio(numerator, denominator));
    }

    /** Stores the value under the given key, as {@code MetricsRun} does. */
    @Override
    public void record(Metric metric, String key, PsiElement element, double numerator, double denominator) {
        final MetricLevel level = metric.getLevel();
        if (level != MetricLevel.METHOD && level != MetricLevel.CLASS && level != MetricLevel.INTERFACE) {
            throw new IllegalArgumentException(metric.getId() + " is a " + level + " metric");
        }
        values.put(key, ratio(numerator, denominator));
    }

    private static String name(Object element) {
        return switch (element) {
            case Project ignored -> "project";
            case FileType fileType -> fileType.getName();
            case Module module -> module.getName();
            case PsiPackage aPackage -> packageName(aPackage);
            case PsiClass aClass -> className(aClass);
            case PsiMethod method -> methodName(method);
            default -> throw new IllegalArgumentException(String.valueOf(element));
        };
    }
}
