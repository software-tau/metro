package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.DeclarativeInlayHintsSettings;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.event.EditorMouseEvent;
import com.intellij.openapi.editor.event.EditorMouseListener;
import com.intellij.openapi.editor.event.EditorMouseMotionListener;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.ex.EditorSettingsExternalizable;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.text.CharArrayUtil;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.BreakdownPopup;
import stau.metro.core.Metric;

import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

/// A plain click on a value of a hint opens what explains it ([MetricExplanation#openValue]), and the mouse has the
/// shape of a hand over the hints. The platform gives the actions of a hint ([ExplainMetricHandler]) only the click
/// with Ctrl (Cmd on macOS), which goes on working and is left to it.
///
/// The platform does not tell which value of a hint is under the mouse, nor whose hint it is, to a listener of the
/// mouse. The hints of the plugin are known by their priority ([#PRIORITY]), and the value by where the click falls
/// along the texts of the hint, which are worked out again, from the values that the editor keeps ([FileValues]).
/// Registered in `plugin.xml`, once for the clicks and once for the moves.
public final class HintMouseListener implements EditorMouseListener, EditorMouseMotionListener {

    /// The priority of the hints of the plugin among those above a line, which tells them from the hints of others.
    static final int PRIORITY = 739;

    private static final @NonNls String PROVIDER_PREFIX = "stau.metro.";
    // Who asks the editor for the hand; a string, for the editor not to hold a class of the plugin
    private static final @NonNls String CURSOR_OWNER = "stau.metro.hints";
    // The room that the platform leaves at both sides of the texts of a hint, in pixels
    private static final int PADDING = 7;
    private static final Key<Boolean> HAND = Key.create("stau.metro.hints.hand");

    /// A value in the hints of a line.
    ///
    /// @param offset where its hint hangs from ([MetricHints.Hint#offset])
    /// @param last   whether it is the last one of its hint
    record LineValue(@NotNull Metric metric, @NotNull String text, int offset, boolean last) {
    }

    @Override
    public void mouseClicked(@NotNull EditorMouseEvent event) {
        final MouseEvent mouse = event.getMouseEvent();
        final Inlay<?> hint = hintAt(event);
        if (hint == null || mouse.getButton() != MouseEvent.BUTTON1 || mouse.getClickCount() != 1
                || mouse.isControlDown() || mouse.isMetaDown() || mouse.isShiftDown() || mouse.isAltDown()) {
            return;
        }
        final Editor editor = event.getEditor();
        final Project project = editor.getProject();
        final PsiFile file = project == null
                ? null : PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
        if (file == null) {
            return;
        }
        event.consume();
        final Rectangle texts = textsOf(hint);
        final int x = mouse.getX() - texts.x;
        final RelativePoint below = new RelativePoint(editor.getContentComponent(),
                new Point(mouse.getX(), texts.y + texts.height));
        if (DumbService.isDumb(project)) {
            BreakdownPopup.sayIndexing(below);
            return;
        }
        ReadAction.nonBlocking(() -> valuesOf(file, editor.getDocument(), hint))
                .withDocumentsCommitted(project)
                .expireWhen(editor::isDisposed)
                .coalesceBy(HintMouseListener.class, editor)
                .finishOnUiThread(ModalityState.defaultModalityState(), values -> {
                    final LineValue value = valueAt(values, x, texts.width, metricsOf(editor));
                    if (value != null) {
                        MetricExplanation.openValue(project, file, value.metric(), ProfileLimits.ofInspection(file),
                                element -> EditorElements.hintOffset(element) == value.offset(), null, below);
                    }
                })
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    @Override
    public void mouseMoved(@NotNull EditorMouseEvent event) {
        showHand(event.getEditor(), hintAt(event) != null);
    }

    @Override
    public void mouseExited(@NotNull EditorMouseEvent event) {
        showHand(event.getEditor(), false);
    }

    private static void showHand(Editor editor, boolean hand) {
        if (editor instanceof EditorEx ex && hand != Boolean.TRUE.equals(editor.getUserData(HAND))) {
            editor.putUserData(HAND, hand ? Boolean.TRUE : null);
            ex.setCustomCursor(CURSOR_OWNER, hand ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
        }
    }

    // The hint of the plugin whose texts are under the mouse
    private static @Nullable Inlay<?> hintAt(EditorMouseEvent event) {
        final Inlay<?> inlay = event.getInlay();
        if (inlay == null || !isHint(inlay)) {
            return null;
        }
        final Rectangle texts = textsOf(inlay);
        return texts != null && texts.width > 0 && texts.contains(event.getMouseEvent().getPoint()) ? inlay : null;
    }

    static boolean isHint(@NotNull Inlay<?> inlay) {
        return inlay.getPlacement() == Inlay.Placement.ABOVE_LINE && inlay.getProperties().getPriority() == PRIORITY;
    }

    // Where the texts of the hint are: it begins at the left of the editor, and they at the indentation of its line
    private static @Nullable Rectangle textsOf(Inlay<?> hint) {
        final Rectangle bounds = hint.getBounds();
        if (bounds == null) {
            return null;
        }
        final Document document = hint.getEditor().getDocument();
        final int line = document.getLineStartOffset(document.getLineNumber(hint.getOffset()));
        final int text = CharArrayUtil.shiftForward(document.getImmutableCharSequence(), line, " \t");
        final int indent = hint.getEditor().offsetToXY(text, false, false).x;
        return new Rectangle(bounds.x + indent, bounds.y, bounds.width - indent, bounds.height);
    }

    // The values of the hints of the line, from left to right
    private static List<LineValue> valuesOf(PsiFile file, Document document, Inlay<?> hint) {
        final List<LineValue> values = new ArrayList<>();
        if (!file.isValid() || !hint.isValid()) {
            return values;
        }
        final int line = document.getLineNumber(hint.getOffset());
        for (final MetricHints.Hint each : MetricHints.collect(file, enabledOptions(file),
                ProfileLimits.ofInspection(file))) {
            if (document.getLineNumber(each.offset()) == line) {
                for (final MetricHints.Value value : each.values()) {
                    values.add(new LineValue(value.metric(), value.text(), each.offset(),
                            value == each.values().getLast()));
                }
            }
        }
        return values;
    }

    // The options of the hints of the language, as Settings | Editor | Inlay Hints has them
    private static Set<HintOption> enabledOptions(PsiFile file) {
        final String provider = PROVIDER_PREFIX
                + (file.getLanguage().isKindOf(JavaLanguage.INSTANCE) ? "java" : "kotlin");
        final DeclarativeInlayHintsSettings settings = DeclarativeInlayHintsSettings.Companion.getInstance();
        final Set<HintOption> enabled = EnumSet.noneOf(HintOption.class);
        for (final HintOption option : HintOption.values()) {
            final Boolean chosen = settings.isOptionEnabled(option.id(), provider);
            if (chosen == null ? option.isEnabledByDefault() : chosen) {
                enabled.add(option);
            }
        }
        return enabled;
    }

    // Some font for the proportions of the texts: that of the editor or that of the labels, as the hints of the user have
    private static FontMetrics metricsOf(Editor editor) {
        final Font font = EditorSettingsExternalizable.getInstance().isUseEditorFontInInlays()
                ? editor.getColorsScheme().getFont(EditorFontType.PLAIN) : UIUtil.getLabelFont();
        return editor.getContentComponent().getFontMetrics(font);
    }

    /// The value at a point of the hints of a line. A separator is of the value before it.
    ///
    /// @param x     where the point is from the left of the hints
    /// @param width how wide the hints are
    static @Nullable LineValue valueAt(@NotNull List<LineValue> values, int x, int width, @NotNull FontMetrics metrics) {
        final int[] widths = values.stream().mapToInt(value ->
                metrics.stringWidth(value.last() ? value.text() : value.text() + EditorTexts.separator())).toArray();
        final long hints = values.stream().filter(LineValue::last).count();
        // the size of the real font, of which only the proportions are known here
        final double scale = (width - hints * 2 * PADDING) / (double) IntStream.of(widths).sum();
        double end = PADDING;
        for (int i = 0; i < widths.length; i++) {
            end += widths[i] * scale;
            if (x < end + (values.get(i).last() ? PADDING : 0)) {
                return values.get(i);
            }
            end += values.get(i).last() ? 2 * PADDING : 0;
        }
        return null;
    }
}
