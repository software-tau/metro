package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/// Where is the code, and how is the metric there? One rectangle per element with code, sized by its lines.
final class MapTab implements ChartTab {

    private static final Logger LOG = Logger.getInstance(MapTab.class);
    private static final int BATCH = 500;

    private final ChartData data;
    private final Predicate<String> navigator;
    private final MapSpans shared;
    private @Nullable MapGroup root;
    // where the user is in the map, which a map built again keeps
    private @Nullable MapNavigation navigation;
    private @Nullable String failure;
    private @NotNull Runnable whenCounted = () -> { };

    /// Called in the EDT: asks for the pointer of every element at once
    MapTab(@NotNull ChartData data, @NotNull Predicate<String> navigator,
           @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> pointers) {
        this(data, navigator, new MapSpans(data.elements().stream().map(ChartElement::name).toList(), pointers));
    }

    /// @param shared the code of the elements, which other maps of the same elements may have counted already
    MapTab(@NotNull ChartData data, @NotNull Predicate<String> navigator, @NotNull MapSpans shared) {
        this.data = data;
        this.navigator = navigator;
        this.shared = shared;
    }

    @Override
    public @NotNull ChartKind kind() {
        return ChartKind.MAP;
    }

    @Override
    public @NotNull JComponent build(@NotNull Disposable parent) {
        if (shared.pointers().isEmpty()) {
            return ChartTab.message(MetroBundle.message("charts.map.no.code"));
        }
        if (!isCounted() && shared.spans() != null) {
            counted(shared.spans());
        }
        if (isCounted()) {
            return map();
        }
        // built again after a count that failed, while indexing say: it is tried again
        failure = null;
        final JPanel holder = new JPanel(new BorderLayout());
        holder.add(ChartTab.message(MetroBundle.message("charts.map.counting")), BorderLayout.CENTER);
        holder.addHierarchyListener(new HierarchyListener() {
            @Override
            public void hierarchyChanged(HierarchyEvent e) {
                if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && holder.isShowing()) {
                    holder.removeHierarchyListener(this);
                    startCounting(parent, ModalityState.stateForComponent(holder), () -> {
                        holder.removeAll();
                        holder.add(map(), BorderLayout.CENTER);
                        holder.revalidate();
                        holder.repaint();
                    });
                }
            }
        });
        return holder;
    }

    /// Runs the action in the EDT when a count ends, also when it fails: whether there is a map to export
    /// ([#exportable]) is known then
    void setWhenCounted(@NotNull Runnable action) {
        whenCounted = action;
    }

    /// The map, once counted; the reason when the count failed
    private JComponent map() {
        if (failure != null) {
            return ChartTab.message(MetroBundle.message("charts.render.failed", failure));
        }
        assert root != null;
        if (root.allItems().isEmpty()) {
            return ChartTab.message(MetroBundle.message("charts.map.no.code"));
        }
        final Set<MapFill> used = root.allItems().stream().map(MapItem::fill).collect(Collectors.toSet());
        assert navigation != null;
        final TreemapPanel panel = new TreemapPanel(data, navigation, navigator, this::openCode);
        final JPanel content = new JPanel(new BorderLayout());
        content.add(breadcrumb(panel), BorderLayout.NORTH);
        content.add(panel, BorderLayout.CENTER);
        content.add(TreemapPanel.legend(MapTexts.legend(data.hasThresholds(), used), true), BorderLayout.SOUTH);
        return ChartTab.withSummary(summary(), content);
    }

    /// Where the map is zoomed in, and the way up
    private static JComponent breadcrumb(TreemapPanel panel) {
        final JBLabel path = new JBLabel();
        final ActionLink up = new ActionLink(MetroBundle.message("charts.map.up"), e -> {
            panel.zoomOut();
            panel.requestFocusInWindow();
        });
        final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(2)));
        bar.add(path);
        bar.add(up);
        final Runnable update = () -> {
            path.setText(MapTexts.breadcrumb(panel.viewPath()));
            up.setVisible(panel.canZoomOut());
        };
        update.run();
        panel.addViewListener(update);
        return bar;
    }

    /// Opens the code of an element in the editor
    ///
    /// @return false when the element has no code now
    boolean openCode(@NotNull String element) {
        return CodeNavigation.open(shared.pointers().get(element));
    }

    /// Counts the lines off the EDT, in batches, each in a read action that gives way to a write action, and
    /// then, in the EDT, keeps them ({@link #counted}) and runs whenDone. Disposing the parent cancels it.
    void startCounting(@NotNull Disposable parent, @NotNull Runnable whenDone) {
        startCounting(parent, ModalityState.defaultModalityState(), whenDone);
    }

    private void startCounting(Disposable parent, ModalityState modality, Runnable whenDone) {
        if (!isCounted() && shared.spans() != null) {
            counted(shared.spans());
        }
        if (isCounted()) {
            whenDone.run();
            return;
        }
        final AtomicBoolean released = new AtomicBoolean();
        if (!Disposer.tryRegister(parent, () -> released.set(true))) {
            return;
        }
        final List<Map.Entry<String, SmartPsiElementPointer<?>>> all = shared.entries();
        AppExecutorUtil.getAppExecutorService().execute(() -> {
            try {
                final Map<String, CodeSpan> spans = new HashMap<>();
                for (int from = 0; from < all.size() && !released.get(); from += BATCH) {
                    final List<Map.Entry<String, SmartPsiElementPointer<?>>> batch =
                            new ArrayList<>(all.subList(from, Math.min(all.size(), from + BATCH)));
                    spans.putAll(ReadAction.nonBlocking(() -> CodeSpans.read(batch))
                            .expireWith(parent)
                            .executeSynchronously());
                }
                inEdt(released, modality, () -> {
                    counted(spans);
                    whenDone.run();
                    whenCounted.run();
                });
            } catch (ProcessCanceledException e) {
                // the tab was closed or rebuilt: nobody waits for the map
            } catch (RuntimeException e) {
                LOG.warn("Stau Metro could not count the lines of the map", e);
                inEdt(released, modality, () -> {
                    failure = e.toString();
                    whenDone.run();
                    whenCounted.run();
                });
            }
        });
    }

    private static void inEdt(AtomicBoolean released, ModalityState modality, Runnable action) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!released.get()) {
                action.run();
            }
        }, modality);
    }

    /// Keeps what the count found: from now on build shows the map at once
    void counted(@NotNull Map<String, CodeSpan> spans) {
        shared.counted(spans);
        root = MapGroup.of(data.metric().getLevel(), data.hasThresholds(), data.elements(), spans);
        navigation = new MapNavigation(root);
        failure = null;
    }

    boolean isCounted() {
        return root != null;
    }

    /// Also while the lines are being counted, when there is no map yet ([#export]) but there will be; not once the
    /// count failed or found no code
    @Override
    public boolean exportable() {
        return !shared.pointers().isEmpty() && failure == null && (root == null || !root.allItems().isEmpty());
    }

    @Override
    public @Nullable ChartExport export() {
        if (root == null || navigation == null || root.allItems().isEmpty()) {
            return null;
        }
        // what is shown: the group the map is zoomed in, with where it is
        return new MapExport(data, navigation.view(),
                navigation.isZoomed() ? MapTexts.breadcrumb(navigation.path()) : null);
    }

    @NotNull List<String> summary() {
        if (root == null) {
            return List.of();
        }
        return MapTexts.summary(data, root, data.elements().size() - root.allItems().size());
    }
}
