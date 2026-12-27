package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.AboveLineIndentedPosition;
import com.intellij.codeInsight.hints.declarative.HintFormat;
import com.intellij.codeInsight.hints.declarative.InlayHintsCollector;
import com.intellij.codeInsight.hints.declarative.InlayHintsProvider;
import com.intellij.codeInsight.hints.declarative.InlayTreeSink;
import com.intellij.codeInsight.hints.declarative.OwnBypassCollector;
import com.intellij.codeInsight.hints.declarative.PresentationTreeBuilder;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiFile;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.newcode.NewCode;

import java.util.EnumSet;
import java.util.Set;

/// The metric hints of Java and Kotlin: above each method, class and interface, the values of the metrics that the
/// options ([HintOption]) switch on, with the threshold that a value goes beyond, of the profile that the inspection
/// checks the file with ([MetricHints], [ProfileLimits#ofInspection]). A click on a value opens what adds up to it, or
/// the help of its metric ([HintMouseListener], [ExplainMetricHandler]). Registered once per language, as
/// `stau.metro.java` in `plugin.xml` and as `stau.metro.kotlin` in the Kotlin descriptor, with the same options; the class
/// itself uses no Kotlin class.
public final class MetricsInlayHintsProvider implements InlayHintsProvider {

    @Override
    public @Nullable InlayHintsCollector createCollector(@NotNull PsiFile file, @NotNull Editor editor) {
        return EditorElements.measures(file) ? new Collector(editor.getDocument()) : null;
    }

    private static final class Collector implements OwnBypassCollector {

        private final Document document;

        Collector(Document document) {
            this.document = document;
        }

        @Override
        public void collectHintsForFile(@NotNull PsiFile file, @NotNull InlayTreeSink sink) {
            final Set<HintOption> enabled = EnumSet.noneOf(HintOption.class);
            for (final HintOption option : HintOption.values()) {
                sink.whenOptionEnabled(option.id(), () -> {
                    enabled.add(option);
                    return Unit.INSTANCE;
                });
            }
            final ProfileLimits limits = ProfileLimits.ofInspection(file);
            for (final MetricHints.Hint hint : MetricHints.collect(file, enabled, limits)) {
                if (!NewCode.shows(hint.element())) continue;
                sink.addPresentation(new AboveLineIndentedPosition(hint.offset(), HintMouseListener.PRIORITY, 0), null,
                        hint.tooltip(), HintFormat.Companion.getDefault(), builder -> {
                            addValues(builder, hint);
                            return Unit.INSTANCE;
                        });
            }
        }

        // Each value by itself, for Ctrl+click on it to open what explains it
        private void addValues(PresentationTreeBuilder builder, MetricHints.Hint hint) {
            String separator = null;
            for (final MetricHints.Value value : hint.values()) {
                if (separator != null) {
                    builder.text(separator, null);
                }
                builder.text(value.text(), ExplainMetricHandler.actionOf(value.metric(), document, hint.offset()));
                separator = EditorTexts.separator();
            }
        }
    }
}
