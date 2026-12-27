package stau.metro.ui.results;

import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.LiteralText;

import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.event.ActionListener;
import java.util.List;

/// What says, beside the filters of a tab, that they hide something: how much is left of how much, in its tooltip which
/// filters hide the rest, and a link that shows it all. Not visible while nothing is hidden.
final class ShownCount extends JPanel {

    private final JBLabel count = new JBLabel();
    private final ActionLink showAll;

    /// @param showAll turns off the filters
    ShownCount(@NotNull ActionListener showAll) {
        super(new BorderLayout(JBUI.scale(8), 0));
        this.showAll = new ActionLink("", showAll);
        setBorder(JBUI.Borders.empty(0, 8));
        add(count, BorderLayout.CENTER);
        add(this.showAll, BorderLayout.EAST);
        setVisible(false);
    }

    @NotNull JBLabel getCount() {
        return count;
    }

    @NotNull ActionLink getLink() {
        return showAll;
    }

    void showNothingHidden() {
        setVisible(false);
    }

    /// @param text  how much is left of how much
    /// @param lines the lines of the tooltip: how much is hidden, and by which filters
    void showHidden(@NotNull @Nls String text, @NotNull List<String> lines) {
        count.setText(text);
        LiteralText.setToolTip(count, lines);
        showAll.setText(MetroBundle.message("ui.rows.show-all"));   // the language may have changed
        setVisible(true);
    }
}
