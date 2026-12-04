package stau.metro.ui.charts;

import com.intellij.CommonBundle;
import com.intellij.ide.ui.LafManagerListener;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.results.ChartData;

import javax.swing.*;
import java.awt.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Non-modal dialog with one tab per question about one metric. It shows the snapshot taken when it
 * opened; the charts are rebuilt when the IDE theme changes.
 */
public final class ChartsDialog extends DialogWrapper {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final ChartData data;
    private final List<ChartTab> tabs;
    private final List<Disposable> contents = new ArrayList<>();
    private final JBTabbedPane tabbedPane = new JBTabbedPane();
    private final String contextLine;

    public ChartsDialog(@NotNull Project project, @NotNull ChartData data, @NotNull Predicate<String> navigator,
                        @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers) {
        this(project, data, navigator, pointers, LocalTime.now());
    }

    /**
     * @param pointers what finds the code of an element, for the map
     * @param taken    when the data were taken, which the title says: the dialog does not follow later updates
     */
    public ChartsDialog(@NotNull Project project, @NotNull ChartData data, @NotNull Predicate<String> navigator,
                        @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers,
                        @NotNull LocalTime taken) {
        super(project, true, IdeModalityType.MODELESS);
        this.data = data;
        tabs = createTabs(data, navigator, pointers);
        contextLine = createContextLine();
        setTitle(MetroBundle.message("charts.dialog.title", data.metric().getDisplayName(),
                LevelNames.shortName(data.metric().getLevel()), TIME.format(taken)));
        setOKButtonText(CommonBundle.getCloseButtonText());
        init();
        ApplicationManager.getApplication().getMessageBus().connect(getDisposable())
                .subscribe(LafManagerListener.TOPIC, source -> rebuild());
    }

    private static List<ChartTab> createTabs(ChartData data, Predicate<String> navigator,
                                             Function<String, SmartPsiElementPointer<?>> pointers) {
        final List<ChartTab> tabs = new ArrayList<>(5);
        for (ChartKind kind : ChartKind.available(data.metric(), data.hasSnapshot())) {
            tabs.add(switch (kind) {
                case DISTRIBUTION -> new DistributionTab(data);
                case CUMULATIVE -> new CumulativeTab(data);
                case CONCENTRATION -> new ConcentrationTab(data, navigator);
                case CHANGES -> new ChangesTab(data, navigator);
                case MAP -> new MapTab(data, navigator, pointers);
            });
        }
        return List.copyOf(tabs);
    }

    private String createContextLine() {
        final String total = NumberTexts.formatCount(data.elements().size());
        final int missing = data.missingCount();
        final String line = missing == 0
                ? MetroBundle.message("charts.context", total)
                : MetroBundle.message("charts.context.missing", total, NumberTexts.formatCount(missing));
        return data.outOfScale() == 0
                ? line
                : MetroBundle.message("charts.context.out.of.scale", line,
                NumberTexts.formatCount(data.outOfScale()));
    }

    @Override
    protected JComponent createCenterPanel() {
        for (ChartTab tab : tabs) {
            final Disposable content = newTabContent();
            contents.add(content);
            tabbedPane.addTab(tab.kind().title(), tab.build(content));
        }
        final List<ChartKind> kinds = tabs.stream().map(ChartTab::kind).toList();
        tabbedPane.setSelectedIndex(kinds.indexOf(ChartKind.initial(kinds)));
        final JBLabel context = new JBLabel(contextLine);
        context.setForeground(UIUtil.getContextHelpForeground());
        context.setBorder(JBUI.Borders.emptyTop(4));
        final JPanel panel = new JPanel(new BorderLayout());
        panel.add(tabbedPane, BorderLayout.CENTER);
        panel.add(context, BorderLayout.SOUTH);
        panel.setPreferredSize(JBUI.size(760, 520));
        return panel;
    }

    private Disposable newTabContent() {
        return Disposer.newDisposable(getDisposable(), "Stau Metro chart tab");
    }

    private void rebuild() {
        for (int i = 0; i < tabs.size(); i++) {
            Disposer.dispose(contents.get(i));
            final Disposable content = newTabContent();
            contents.set(i, content);
            tabbedPane.setComponentAt(i, tabs.get(i).build(content));
        }
    }

    @NotNull
    @Override
    public Action[] createActions() {
        return new Action[]{getOKAction()};
    }

    @Override
    @NonNls
    protected String getDimensionServiceKey() {
        return "StauMetro.ChartsDialog";
    }

    @NotNull List<String> tabTitles() {
        final List<String> titles = new ArrayList<>(tabbedPane.getTabCount());
        for (int i = 0; i < tabbedPane.getTabCount(); i++) {
            titles.add(tabbedPane.getTitleAt(i));
        }
        return titles;
    }

    int selectedTab() {
        return tabbedPane.getSelectedIndex();
    }

    @NotNull String contextLine() {
        return contextLine;
    }

    @NotNull JComponent tabContent(int index) {
        return (JComponent) tabbedPane.getComponentAt(index);
    }
}
