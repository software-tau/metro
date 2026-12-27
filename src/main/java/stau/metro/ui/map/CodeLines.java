package stau.metro.ui.map;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// The code of the elements of the map, read once: the elements are the same whatever the map is colored by, and the
/// next results of the project read again only those of the files changed since.
final class CodeLines {

    // The elements read in one read action, which gives way to the writes
    private static final int BATCH = 200;

    /// A span, and the state of the file it was read in
    private record Known(@NotNull VirtualFile file, long stamp, @Nullable CodeSpan span) {
    }

    private final Project project;
    private final Map<MapElement, Known> known = new ConcurrentHashMap<>();

    CodeLines(@NotNull Project project) {
        this.project = project;
    }

    /// Off the EDT, without a read action and under an indicator, which cancels it. While the IDE indexes it waits: the
    /// package of an element may come from the index.
    ///
    /// @return the span of each element of the source whose code was found
    @NotNull Map<MapElement, CodeSpan> spansOf(@NotNull Collection<MapElement> elements, @NotNull MapSource source) {
        final List<Map.Entry<MapElement, SmartPsiElementPointer<?>>> pointers = new ArrayList<>(elements.size());
        for (MapElement element : elements) {
            final SmartPsiElementPointer<?> pointer = source.pointerOf(element);
            if (pointer != null) {
                pointers.add(Map.entry(element, pointer));
            }
        }
        final Map<MapElement, CodeSpan> spans = new HashMap<>();
        for (int from = 0; from < pointers.size(); from += BATCH) {
            ProgressManager.checkCanceled();
            final var batch = pointers.subList(from, Math.min(pointers.size(), from + BATCH));
            final Map<MapElement, Known> read = ReadAction.nonBlocking(() -> read(batch))
                    .inSmartMode(project).expireWith(project).executeSynchronously();
            known.putAll(read);
            read.forEach((element, found) -> {
                if (found.span() != null) {
                    spans.put(element, found.span());
                }
            });
        }
        return spans;
    }

    // In a read action
    private Map<MapElement, Known> read(List<Map.Entry<MapElement, SmartPsiElementPointer<?>>> pointers) {
        final Map<MapElement, Known> read = new HashMap<>();
        for (Map.Entry<MapElement, SmartPsiElementPointer<?>> entry : pointers) {
            ProgressManager.checkCanceled();
            final VirtualFile file = entry.getValue().getVirtualFile();
            if (file == null) {
                continue;
            }
            final long stamp = CodeSpans.stampOf(project, file);
            final Known before = known.get(entry.getKey());
            read.put(entry.getKey(), before != null && before.stamp() == stamp && before.file().equals(file) ? before
                    : new Known(file, stamp, CodeSpans.of(entry.getValue())));
        }
        return read;
    }
}
