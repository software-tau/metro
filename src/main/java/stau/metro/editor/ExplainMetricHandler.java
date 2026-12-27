package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.InlayActionData;
import com.intellij.codeInsight.hints.declarative.InlayActionHandler;
import com.intellij.codeInsight.hints.declarative.InlayActionPayload;
import com.intellij.codeInsight.hints.declarative.StringInlayActionPayload;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.event.EditorMouseEvent;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.profile.MetricsProfileRepository;

import java.awt.Point;
import java.awt.Rectangle;

/// What Ctrl+click (Cmd+click on macOS) on a value of a hint does, the same as a plain click ([HintMouseListener]): it
/// opens what adds up to the value for the element below the hint, or the help of its metric if it is not told in parts
/// ([MetricExplanation#openValue]). Registered in `plugin.xml` under [#ID].
///
/// The action of a value says its metric and the column of the declaration, `method.cc:4`. The line is that of the
/// hint, which moves with the text while the code above is edited. The hint alone would not do: the platform draws in
/// one line the hints of all the declarations of a line.
public final class ExplainMetricHandler implements InlayActionHandler {

    /// The id of the handler, as in `plugin.xml`.
    static final @NonNls String ID = "stau.metro.explain";

    private static final char COLUMN_SEPARATOR = ':';

    /// The action of the value of a metric in a hint.
    ///
    /// @param offset where the hint hangs from ([MetricHints.Hint#offset])
    static @NotNull InlayActionData actionOf(@NotNull Metric metric, @NotNull Document document, int offset) {
        final int column = offset - document.getLineStartOffset(document.getLineNumber(offset));
        return new InlayActionData(new StringInlayActionPayload(metric.getId() + COLUMN_SEPARATOR + column), ID);
    }

    @Override
    public void handleClick(@NotNull EditorMouseEvent e, @NotNull InlayActionPayload payload) {
        final Project project = e.getEditor().getProject();
        final Inlay<?> inlay = e.getInlay();
        if (project == null || inlay == null || !(payload instanceof StringInlayActionPayload value)) {
            return;
        }
        final Document document = e.getEditor().getDocument();
        final PsiFile file = PsiDocumentManager.getInstance(project).getPsiFile(document);
        final int separator = value.getText().lastIndexOf(COLUMN_SEPARATOR);
        final Metric metric = MetricsProfileRepository.getInstance().getMetric(value.getText().substring(0, separator));
        // The IDE draws the hints of the last session as a file opens: the metric may be gone
        if (file == null || metric == null) {
            return;
        }
        final int offset = document.getLineStartOffset(document.getLineNumber(inlay.getOffset()))
                + Integer.parseInt(value.getText().substring(separator + 1));
        final Rectangle bounds = inlay.getBounds();
        final Point mouse = e.getMouseEvent().getPoint();
        MetricExplanation.openValue(project, file, metric, ProfileLimits.ofInspection(file),
                element -> EditorElements.hintOffset(element) == offset, null,
                new RelativePoint(e.getEditor().getContentComponent(),
                        bounds == null ? mouse : new Point(mouse.x, bounds.y + bounds.height)));
    }
}
