package stau.metro.baseline;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.settings.SharedFiles;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/// Why some values are accepted, as the user is asked for it, whether they accept them in the results or in the
/// editor. The question names what is accepted, where it is saved and until when it is not reported.
public final class AcceptanceReason {

    /// The values of an element that the question names at most; of more, it names the first ones and counts the rest.
    private static final int MAX_NAMED = 6;

    private AcceptanceReason() {
    }

    /// A value as the question names it: "Weighted Method Complexity 120", as the panels of the editor do.
    public static @NotNull String nameOf(@NotNull Metric metric, double value) {
        return metric.getDisplayName() + ' ' + MetricValueFormat.formatInText(metric, value);
    }

    /// Asks for the reason of accepting values of an element, with a dialog. In the EDT.
    ///
    /// @param name    the element as the user sees it
    /// @param values  the values, each as [#nameOf] names it
    /// @param current the reason to offer, or `null`
    /// @return the reason, empty if the user gave none; `null` if they cancelled
    public static @Nullable String ask(@NotNull Project project, @NotNull String name, @NotNull List<String> values,
                                       @Nullable String current) {
        return askWithMethods(project, name, values, Map.of(), current);
    }

    /// Asks for the one reason of accepting values of a class and of its methods, as [#ask] does for an element. The
    /// values of the class are named, and those of the methods too if they are all of one; those of several methods are
    /// counted.
    ///
    /// @param values  the values of the class, which may have none
    /// @param methods the values of each of its methods that has any, by the method as the user sees it
    public static @Nullable String askWithMethods(@NotNull Project project, @NotNull String name,
                                                  @NotNull List<String> values,
                                                  @NotNull Map<String, List<String>> methods,
                                                  @Nullable String current) {
        final int methodValues = methods.values().stream().mapToInt(List::size).sum();
        final List<String> accepted = named(values);
        if (methods.size() == 1) {
            final Map.Entry<String, List<String>> only = methods.entrySet().iterator().next();
            named(only.getValue()).forEach(value ->
                    accepted.add(MetroBundle.message("baseline.accept.values.of-method", value, only.getKey())));
        } else if (methodValues > 0) {
            accepted.add(MetroBundle.message("baseline.accept.values.of-methods",
                    NumberTexts.formatCount(methodValues), methodValues, NumberTexts.formatCount(methods.size())));
        }
        // One is in the sentence; several, each in its line, as their names are long
        return show(project, name + '\n' + (accepted.size() == 1
                ? question(project, accepted.getFirst(), values.size() + methodValues)
                : accepted.stream().map(value -> "\u2022 " + value + '\n').collect(Collectors.joining()) + '\n'
                        + question(project, MetroBundle.message("baseline.accept.values.these"),
                                values.size() + methodValues)), current);
    }

    // The first values and, of too many, how many more there are
    private static List<String> named(List<String> values) {
        final List<String> named = new ArrayList<>(values);
        if (values.size() > MAX_NAMED) {
            final int shown = MAX_NAMED - 1;
            named.subList(shown, named.size()).clear();
            named.add(MetroBundle.message("baseline.accept.values.more",
                    NumberTexts.formatCount(values.size() - shown)));
        }
        return named;
    }

    /// Asks for the one reason of accepting several values of any elements, as [#ask] does for an element.
    public static @Nullable String askForSeveral(@NotNull Project project, int values, @Nullable String current) {
        return show(project, question(project, MetroBundle.message("baseline.accept.values",
                NumberTexts.formatCount(values), values), values), current);
    }

    private static @Nls String question(Project project, String accepted, int count) {
        return MetroBundle.message(count == 1 ? "baseline.accept.prompt" : "baseline.accept.prompt.several", accepted,
                SharedFiles.pathOf(project, ProjectBaseline.FILE_NAME));
    }

    // A message that is not HTML, which this dialog shows as it is, a line for each: a name may have a "<init>". Its
    // button says what it does, which Messages.showInputDialog has no parameter for; without a display that one is
    // called, for the answer of a test
    private static @Nullable String show(Project project, @Nls String prompt, @Nullable String current) {
        final String title = MetroBundle.message("baseline.accept.title");
        final Application application = ApplicationManager.getApplication();
        if (application.isUnitTestMode() || application.isHeadlessEnvironment()) {
            return Messages.showInputDialog(project, prompt, title, null, current, null);
        }
        final AcceptDialog dialog = new AcceptDialog(project, prompt, title, current);
        dialog.show();
        return dialog.getInputString();
    }

    private static final class AcceptDialog extends Messages.InputDialog {

        AcceptDialog(@NotNull Project project, @Nls String prompt, @Nls String title, @Nullable String current) {
            super(project, prompt, title, null, current, null);
            setOKButtonText(MetroBundle.message("baseline.accept.ok"));
        }
    }

    /// The reason that the acceptances of all the metrics and elements share, to offer it again; `null` when they have
    /// none or differ.
    public static @Nullable String sharedBy(@NotNull Acceptances acceptances,
                                            @NotNull Collection<Acceptance.Key> keys) {
        String reason = null;
        for (final Acceptance.Key key : keys) {
            final Acceptance acceptance = acceptances.get(key);
            final String each = acceptance == null ? null : acceptance.reason();
            if (each == null || reason != null && !reason.equals(each)) {
                return null;
            }
            reason = each;
        }
        return reason;
    }
}
