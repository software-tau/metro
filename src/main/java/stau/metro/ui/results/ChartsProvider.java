package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;

import javax.swing.*;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The charts of the columns of the results, the only way the results reach them. The charts need the charts module of
 * the IDE, which not every IDE has: they are optional content modules of the plugin ({@code stau.metro.charts.*}),
 * whose classes the main class loader cannot see, and that register the one implementation when they load. Without
 * it the results have no Charts... button or items, except that a disabled Charts plugin leaves the button, disabled,
 * to say so ({@link ChartsAction}).
 */
public interface ChartsProvider {

    ExtensionPointName<ChartsProvider> EP_NAME = new ExtensionPointName<>("stau.metro.chartsProvider");

    /**
     * @return the charts of this IDE, or null when it has no charts module (Android Studio, or the Charts plugin
     * disabled)
     */
    static @Nullable ChartsProvider getInstance() {
        final List<ChartsProvider> providers = EP_NAME.getExtensionList();
        return providers.isEmpty() ? null : providers.get(0);
    }

    /**
     * @param hasSnapshot whether the results have values of the metric in a snapshot to compare with
     * @return whether the charts dialog has at least one tab for the metric
     */
    boolean hasCharts(@NotNull Metric metric, boolean hasSnapshot);

    /**
     * @param source    the columns of the results table, which the dialog lets the user switch between
     * @param navigator selects an element in the results table; false when the table no longer has it
     * @param pointers  what finds the code of an element, for the map
     * @return the non-modal dialog with the charts of the column, not shown yet
     */
    @NotNull DialogWrapper createDialog(@NotNull Project project, @NotNull ChartSource source,
                                        @NotNull Predicate<String> navigator,
                                        @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers);

    /**
     * @param data   the values of the whole run of a metric, with the limits to draw (see {@link ChartData#ofValues})
     * @param parent disposed when the component is no longer shown
     * @return a small histogram of the values, with a line at each limit, for the threshold editor; a text instead
     * when there is nothing to draw
     */
    @NotNull JComponent createHistogram(@NotNull ChartData data, @NotNull Disposable parent);

    /**
     * @param data the values of a column over the runs of the history (see {@link EvolutionData})
     * @return the non-modal dialog with the evolution of the column, not shown yet
     */
    @NotNull DialogWrapper createEvolutionDialog(@NotNull Project project, @NotNull EvolutionData data);

    /**
     * @return the dialog with the charts of one metric, without others to switch to
     */
    default @NotNull DialogWrapper createDialog(@NotNull Project project, @NotNull ChartData data,
                                                @NotNull Predicate<String> navigator,
                                                @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers) {
        return createDialog(project, ChartSource.of(data), navigator, pointers);
    }
}
