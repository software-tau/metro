package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.AboveLineIndentedPosition;
import com.intellij.codeInsight.hints.declarative.HintFormat;
import com.intellij.codeInsight.hints.declarative.InlayHintsCollector;
import com.intellij.codeInsight.hints.declarative.InlayHintsProvider;
import com.intellij.codeInsight.hints.declarative.InlayTreeSink;
import com.intellij.codeInsight.hints.declarative.OwnBypassCollector;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiFile;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ui.LiteralText;

import java.util.EnumSet;
import java.util.Set;

/// The metric hints of Java and Kotlin: above each method, class and interface, the values of the metrics that the
/// options ([HintOption]) switch on, with the threshold of the last used profile that a value goes beyond
/// ([MetricHints]). Registered once per language, as `stau.metro.java` in `plugin.xml` and as `stau.metro.kotlin` in
/// the Kotlin descriptor, with the same options; the class itself uses no Kotlin class.
public final class MetricsInlayHintsProvider implements InlayHintsProvider {

    @Override
    public @Nullable InlayHintsCollector createCollector(@NotNull PsiFile file, @NotNull Editor editor) {
        return EditorElements.measures(file) ? new Collector() : null;
    }

    private static final class Collector implements OwnBypassCollector {

        @Override
        public void collectHintsForFile(@NotNull PsiFile file, @NotNull InlayTreeSink sink) {
            final Set<HintOption> enabled = EnumSet.noneOf(HintOption.class);
            for (final HintOption option : HintOption.values()) {
                sink.whenOptionEnabled(option.id(), () -> {
                    enabled.add(option);
                    return Unit.INSTANCE;
                });
            }
            final ProfileLimits limits = ProfileLimits.of(ProfileLimits.LAST_USED, file.getProject());
            for (final MetricHints.Hint hint : MetricHints.collect(file, enabled, limits)) {
                sink.addPresentation(new AboveLineIndentedPosition(hint.offset(), 0, 0), null,
                        LiteralText.html(hint.tooltip()), HintFormat.Companion.getDefault(), builder -> {
                            builder.text(hint.text(), null);
                            return Unit.INSTANCE;
                        });
            }
        }
    }
}
