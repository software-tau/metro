package stau.metro.ui.file;

import com.intellij.ui.JBColor;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.LiteralText;
import stau.metro.ui.WrappingLabel;

import javax.swing.Icon;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.event.ActionListener;

/// The top of the tab My Changes: what the changes did, in the whole width and in as many lines as it needs, and under
/// it what was compared, the option to check each commit and the link to compare again.
final class ChangesHeader extends JPanel {

    /// Under this width the option goes in a line of its own.
    private static final int ONE_LINE_WIDTH = 620;

    private final JPanel summaryLine = new JPanel(new BorderLayout(JBUI.scale(4), 0));
    private final JBLabel compared = new CutLabel();
    private final ActionLink again;
    private final JBCheckBox beforeCommit = new JBCheckBox();
    private @Nls String summary = "";
    private boolean narrow = false;

    /// @param compareAgain what the link does
    ChangesHeader(@NotNull Runnable compareAgain) {
        super(new BorderLayout());
        again = new ActionLink("", (ActionListener) event -> compareAgain.run());
        setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()), JBUI.Borders.empty(4, 8)));
        summaryLine.setOpaque(false);
        compared.setFont(JBFont.small());
        compared.setForeground(UIUtil.getContextHelpForeground());
        beforeCommit.setOpaque(false);
        beforeCommit.addActionListener(
                event -> StauMetroConfig.getInstance().setCheckBeforeCommit(beforeCommit.isSelected()));
        label();
        place();
    }

    /// Writes its texts in the language of the plugin.
    void label() {
        again.setText(MetroBundle.message("changes.again"));
        beforeCommit.setText(MetroBundle.message("changes.before-commit"));
        LiteralText.setToolTip(beforeCommit, MetroBundle.message("changes.before-commit.tooltip"));
    }

    /// @param icon how bad it is, or `null`
    /// @param did  what the changes did
    /// @param with what was compared with what
    void show(@Nullable Icon icon, @NotNull @Nls String did, @NotNull @Nls String with) {
        summary = did;
        final WrappingLabel text = new WrappingLabel(did, false);
        text.setFont(JBFont.label().asBold());
        final JBLabel mark = new JBLabel(icon);
        mark.setVerticalAlignment(JBLabel.TOP);
        mark.setVisible(icon != null);
        summaryLine.removeAll();
        summaryLine.add(mark, BorderLayout.WEST);
        summaryLine.add(text, BorderLayout.CENTER);
        summaryLine.setVisible(!did.isEmpty());
        compared.setText(with);
        LiteralText.setToolTip(compared, with);
        revalidate();
    }

    /// Shows the option as it is now.
    ///
    /// @param offered whether there are commits to check
    void showOption(boolean offered) {
        beforeCommit.setSelected(StauMetroConfig.getInstance().isCheckBeforeCommit());
        beforeCommit.setVisible(offered);
    }

    private void place() {
        removeAll();
        final JPanel line = new JPanel(new BorderLayout(JBUI.scale(12), 0));
        line.setOpaque(false);
        line.add(compared, BorderLayout.CENTER);
        if (narrow) {
            line.add(again, BorderLayout.EAST);
            add(beforeCommit, BorderLayout.SOUTH);
        } else {
            final JPanel options = new JPanel(new BorderLayout(JBUI.scale(12), 0));
            options.setOpaque(false);
            options.add(beforeCommit, BorderLayout.WEST);
            options.add(again, BorderLayout.EAST);
            line.add(options, BorderLayout.EAST);
        }
        add(summaryLine, BorderLayout.NORTH);
        add(line, BorderLayout.CENTER);
        revalidate();
    }

    /// Places its parts for a width, before whoever has it asks for its height.
    void fitWidth(int width) {
        final boolean tight = width < JBUI.scale(ONE_LINE_WIDTH);
        if (tight != narrow) {
            narrow = tight;
            place();
        }
    }

    @NotNull ActionLink getAgain() {
        return again;
    }

    /// What it says that the changes did.
    @NotNull @Nls String getSummary() {
        return summary;
    }

    @NotNull JBCheckBox getBeforeCommit() {
        return beforeCommit;
    }
}
