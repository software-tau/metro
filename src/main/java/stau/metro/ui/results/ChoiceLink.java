package stau.metro.ui.results;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.components.DropDownLink;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/// A filter of the Summary as a link with its choice in the text, such as "Severity: errors", that opens the choices
/// with a mark on the one of now. Each says how many hot spots it would leave, and typing in the list looks for one.
final class ChoiceLink<T> extends DropDownLink<String> {

    /// A choice of the list.
    ///
    /// @param group the title of the choices from this one on; `null` for one of the same group as the one before
    /// @param value what it chooses; `null` for no filter
    /// @param count how many hot spots it leaves
    record Choice<T>(@Nullable @Nls String group, @Nullable T value, @NotNull @Nls String text, int count) {
    }

    private final Supplier<List<Choice<T>>> choices;
    private final Consumer<@Nullable T> chosen;
    private @Nullable T value = null;
    private Supplier<List<AnAction>> others = List::of;

    /// @param choices the choices of now, asked for each time the list opens
    /// @param chosen  is given the value of the choice made
    ChoiceLink(@NotNull Supplier<List<Choice<T>>> choices, @NotNull Consumer<@Nullable T> chosen) {
        super("", link -> ((ChoiceLink<?>) link).popup());
        this.choices = choices;
        this.chosen = chosen;
    }

    void showChoice(@Nullable T newValue, @NotNull @Nls String text) {
        value = newValue;
        setText(text);
    }

    /// @param others the items of the list after the choices, which choose nothing, asked for each time it opens
    void setOtherItems(@NotNull Supplier<List<AnAction>> others) {
        this.others = others;
    }

    private JBPopup popup() {
        return JBPopupFactory.getInstance().createActionGroupPopup(null, choiceActions(),
                DataManager.getInstance().getDataContext(this), JBPopupFactory.ActionSelectionAid.SPEEDSEARCH, true);
    }

    /// What the list has.
    @NotNull DefaultActionGroup choiceActions() {
        final DefaultActionGroup group = new DefaultActionGroup();
        for (Choice<T> choice : choices.get()) {
            if (choice.group() != null) {
                group.addSeparator(choice.group());
            }
            group.add(new ChoiceAction(choice));
        }
        group.addAll(others.get());
        return group;
    }

    private final class ChoiceAction extends DumbAwareToggleAction {

        private final Choice<T> choice;

        private ChoiceAction(Choice<T> choice) {
            super();
            this.choice = choice;
            // The names of metrics are not mnemonics. The count is in the text: as its secondary text, the platform
            // paints it in a gray that is hardly seen in the dark theme
            getTemplatePresentation().setText(MetroBundle.message("summary.filter.choice", choice.text(),
                    NumberTexts.formatCount(choice.count())), false);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public boolean isSelected(@NotNull AnActionEvent event) {
            return Objects.equals(value, choice.value());
        }

        // The one marked, chosen again, stays
        @Override
        public void setSelected(@NotNull AnActionEvent event, boolean selected) {
            if (selected) {
                chosen.accept(choice.value());
            }
        }
    }
}
