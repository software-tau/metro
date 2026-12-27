package stau.metro.export;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsRun;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Stream;

/// Finds where the methods, classes and interfaces of a run are declared, from the elements the run keeps for
/// navigation: the file of the element relative to a root directory, and the lines from the start of the declaration
/// (its annotations and modifiers, not the comment that documents it) to its end. A light element (a Kotlin light
/// class or method) is located at its navigation element, the Kotlin declaration.
///
/// Packages, modules, file types and the project have no file of their own and are never located. Neither is an element
/// whose file is outside the root, nor one the pointer of the run no longer finds (its file was deleted, say), nor any
/// element of a run read from a snapshot, which keeps no elements.
///
/// Each call reads the PSI in a read action of its own; it may be called from any thread but not from inside a write
/// action. The line starts of each file are worked out once and kept while the PSI does not change, so that a file with
/// many hot spots is not read again for each of them; use a locator for one export, not for longer.
public final class PsiSourceLocator implements SourceLocator {

    private final MetricsRun run;
    private final @Nullable VirtualFile root;
    private final Map<VirtualFile, FileLines> lines = new ConcurrentHashMap<>();
    private final Function<PsiFile, CharSequence> texts;

    /// @param root the directory the paths are relative to; `null` locates nothing
    public PsiSourceLocator(@NotNull MetricsRun run, @Nullable VirtualFile root) {
        this(run, root, PsiSourceLocator::textOf);
    }

    // What reads the text of a file can be replaced, to count how often it is read
    PsiSourceLocator(@NotNull MetricsRun run, @Nullable VirtualFile root,
                     @NotNull Function<PsiFile, CharSequence> texts) {
        this.run = run;
        this.root = root;
        this.texts = texts;
    }

    /// The locator of a run of the project, with the paths relative to the directory of the project.
    public static @NotNull SourceLocator of(@NotNull Project project, @NotNull MetricsRun run) {
        return new PsiSourceLocator(run, directoryOf(project));
    }

    /// The directory that the paths of the project are relative to: the one that was opened, which is the one that the CI
    /// command is given, so that both write the same paths. What the platform guesses is only for a project whose content
    /// is all elsewhere, as one with its settings in a directory of their own: the guess is the least deep of the
    /// directory opened and the content roots, which for a project with a module outside its directory, such as an
    /// included build, may be one that no file of the project itself is in.
    public static @Nullable VirtualFile directoryOf(@NotNull Project project) {
        final String basePath = project.getBasePath();
        final VirtualFile opened = basePath == null ? null : LocalFileSystem.getInstance().findFileByPath(basePath);
        return opened != null && hasContent(project, opened) ? opened : ProjectUtil.guessProjectDir(project);
    }

    // Whether the project has a content or source root in the directory; a content root around it does not say that
    // some file is in it
    private static boolean hasContent(@NotNull Project project, @NotNull VirtualFile directory) {
        return ReadAction.computeBlocking(() -> {
            final ProjectRootManager roots = ProjectRootManager.getInstance(project);
            return Stream.of(roots.getContentRoots(), roots.getContentSourceRoots()).flatMap(Arrays::stream)
                    .anyMatch(root -> VfsUtilCore.isAncestor(directory, root, false));
        });
    }

    @Override
    public @Nullable SourceLocation locate(@NotNull MetricLevel level, @NotNull String element) {
        if (root == null
                || level != MetricLevel.METHOD && level != MetricLevel.CLASS && level != MetricLevel.INTERFACE) {
            return null;
        }
        final SmartPsiElementPointer<?> pointer = run.getResults(level).getElementPointerForMeasuredObject(element);
        return pointer == null ? null : ReadAction.computeBlocking(() -> locate(pointer, root));
    }

    /// Looks for the repository on the disk each time that it is called.
    @Override
    public @NonNls @NotNull String directoryInRepository() {
        // null for a file system that is not on the disk, where toNioPath would throw
        final Path directory = root == null ? null : root.getFileSystem().getNioPath(root);
        final String inRepository = directory == null ? null : RepositoryPath.of(directory);
        return inRepository == null ? "" : inRepository;
    }

    // In a read action
    private @Nullable SourceLocation locate(@NotNull SmartPsiElementPointer<?> pointer,
                                                   @NotNull VirtualFile root) {
        final PsiElement element = pointer.getElement();
        if (element == null || !element.isValid()) {
            return null;
        }
        final PsiElement source = element.getNavigationElement();
        final PsiFile file = source == null ? null : source.getContainingFile();
        final TextRange range = source == null ? null : source.getTextRange();
        if (file == null || range == null) {
            return null;
        }
        final VirtualFile virtualFile = file.getOriginalFile().getVirtualFile();
        final String path = virtualFile == null ? null : VfsUtilCore.getRelativePath(virtualFile, root, '/');
        if (path == null || path.isEmpty()) {
            return null;
        }
        final int start = declarationStart(source, range);
        final int end = Math.max(start, range.getEndOffset() - 1);
        final FileLines fileLines = linesOf(virtualFile, file);
        return new SourceLocation(path, fileLines.lineOf(start), fileLines.lineOf(end));
    }

    // The line starts of the file, kept while nothing in the PSI of the project has changed since they were worked out
    private @NotNull FileLines linesOf(@NotNull VirtualFile virtualFile, @NotNull PsiFile file) {
        final long stamp = PsiManager.getInstance(file.getProject()).getModificationTracker().getModificationCount();
        final FileLines known = lines.get(virtualFile);
        if (known != null && known.stamp == stamp) {
            return known;
        }
        final FileLines made = new FileLines(stamp, LineStarts.of(texts.apply(file)));
        lines.put(virtualFile, made);
        return made;
    }

    private record FileLines(long stamp, @NotNull LineStarts starts) {
        int lineOf(int offset) {
            return starts.lineOf(offset);
        }
    }

    /// Where the lines of a text start, to find the line of an offset by binary search. Lines end with `\n`, `\r` or
    /// `\r\n`, as `StringUtil.offsetToLineNumber` does.
    static final class LineStarts {

        private final int[] starts;   // the offset after each line feed
        private final int length;

        private LineStarts(int[] starts, int length) {
            this.starts = starts;
            this.length = length;
        }

        static @NotNull LineStarts of(@NotNull CharSequence text) {
            int[] starts = new int[16];
            int count = 0;
            for (int i = 0; i < text.length(); i++) {
                final char c = text.charAt(i);
                // \r\n is one break, which the platform counts at its \r
                if (c == '\r' || c == '\n' && (i == 0 || text.charAt(i - 1) != '\r')) {
                    if (count == starts.length) {
                        starts = Arrays.copyOf(starts, count * 2);
                    }
                    starts[count++] = i + 1;
                }
            }
            return new LineStarts(Arrays.copyOf(starts, count), text.length());
        }

        /// The line of the offset, from 1; an offset past the end is the end
        int lineOf(int offset) {
            final int at = Math.min(offset, length);
            int low = 0;
            int high = starts.length;   // the line feeds that end before the offset
            while (low < high) {
                final int middle = (low + high) >>> 1;
                if (starts[middle] <= at) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            return low + 1;
        }
    }

    // The start of the first child that is not a comment or blank: the declaration without its documentation comment
    static int declarationStart(@NotNull PsiElement element, @NotNull TextRange range) {
        for (PsiElement child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof PsiComment) && !(child instanceof PsiWhiteSpace) && child.getTextLength() > 0) {
                return child.getTextRange().getStartOffset();
            }
        }
        return range.getStartOffset();
    }

    // The text the offsets of the PSI are in: the document while it is committed, else the text of the PSI itself
    private static @NotNull CharSequence textOf(@NotNull PsiFile file) {
        final PsiDocumentManager documents = PsiDocumentManager.getInstance(file.getProject());
        final Document document = documents.getCachedDocument(file);
        return document != null && documents.isCommitted(document)
                ? document.getImmutableCharSequence() : file.getText();
    }
}
