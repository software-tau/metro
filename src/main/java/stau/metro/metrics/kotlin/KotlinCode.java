package stau.metro.metrics.kotlin;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiWhiteSpace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.kdoc.psi.api.KDoc;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtProperty;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.LineCounts;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// The code of a method row, which the measures of methods walk.
///
/// - For a function, a secondary constructor or an accessor: its declaration, whole.
/// - For an `<init>` row ([KotlinRows#isInitRow]): the initialization code of its class
///   ([KotlinRows#initializationOf]), in document order: the primary constructor, the supertype calls and delegations
///   of the header and the `init` blocks, whole, and the initializer or the delegate of each property, or the
///   initializer of its explicit backing field (`field = ...`, [KotlinRows#fieldInitializerOf]) (not the rest
///   of the property: its modifiers, name, type, KDoc or accessors). The members of the object expressions and local
///   classes inside it ([KotlinRows#isMemberMethod]) have rows of their own, and the code leaves them out
///   ([#skips]); the rest of those classes, as the lambdas and local functions, is part of it.
///
/// The code of the file class row ([#ofFileClass]) is made of pieces too, its top-level functions and properties,
/// whole; nothing in it is skipped. Only its lines are asked for.
///
/// A walk of the code visits each of its [#roots] with [#accept] and does not enter an element that [#skips]
/// accepts. The walks up the tree from an element of the code stop at a boundary ([#isBoundary]), which is no code
/// that nests: the declaration of a function, or each piece of the initialization (the property, for its initializer
/// or its delegate).
final class KotlinCode {

    private final PsiElement row;
    private final List<PsiElement> roots;
    private final Set<PsiElement> boundaries;
    private final boolean initialization;
    // whether the code is made of several roots, whose lines are counted together: that of an `<init>` row or of the
    // file class
    private final boolean pieces;

    private KotlinCode(PsiElement row, List<PsiElement> roots, Set<PsiElement> boundaries, boolean initialization,
                       boolean pieces) {
        this.row = row;
        this.roots = roots;
        this.boundaries = boundaries;
        this.initialization = initialization;
        this.pieces = pieces;
    }

    /// The code of the method row: the initialization of its class for an `<init>` row (a `KtClassOrObject`), the
    /// element itself for any other.
    static @NotNull KotlinCode of(@NotNull PsiElement row) {
        if (!KotlinRows.isInitRow(row)) {
            return new KotlinCode(row, List.of(row), Set.of(row), false, false);
        }
        final List<PsiElement> roots = new ArrayList<>();
        final Set<PsiElement> boundaries = new HashSet<>();
        for (final KtElement piece : KotlinRows.initializationOf((KtClassOrObject) row)) {
            boundaries.add(piece);
            if (piece instanceof KtProperty property) {
                addRoot(roots, property.getInitializer());
                addRoot(roots, property.getDelegate());
                addRoot(roots, KotlinRows.fieldInitializerOf(property));
            } else {
                roots.add(piece);
            }
        }
        return new KotlinCode(row, List.copyOf(roots), boundaries, true, true);
    }

    /// The code of the file class row of the file ([KotlinRows#hasFileClassRow]): its top-level functions and
    /// properties ([KotlinRows#topLevelCode]), whole, KDoc included.
    static @NotNull KotlinCode ofFileClass(@NotNull KtFile file) {
        final List<PsiElement> roots = List.copyOf(KotlinRows.topLevelCode(file));
        return new KotlinCode(file, roots, Set.copyOf(roots), false, true);
    }

    private static void addRoot(List<PsiElement> roots, @Nullable PsiElement root) {
        if (root != null) {
            roots.add(root);
        }
    }

    /// The elements whose trees make up the code, in document order; they do not overlap.
    @NotNull List<PsiElement> roots() {
        return roots;
    }

    /// Whether this is the code of an `<init>` row.
    boolean isInitialization() {
        return initialization;
    }

    /// Lets each root accept the visitor, in document order. A recursive visitor should not enter what [#skips]
    /// accepts.
    void accept(@NotNull PsiElementVisitor visitor) {
        for (final PsiElement root : roots) {
            root.accept(visitor);
        }
    }

    /// Whether a walk of the code leaves the element and what is inside it out: in the initialization code, a member
    /// of an object expression or a local class, which has a row of its own; nothing in the code of any other row.
    boolean skips(@NotNull PsiElement element) {
        return initialization && KotlinRows.isMemberMethod(element);
    }

    /// Whether the walks up the tree from an element of the code stop at the element: the declaration of the row, or
    /// a piece of the initialization. A boundary is never a decision nor a level of nesting of the code.
    boolean isBoundary(@Nullable PsiElement element) {
        return element != null && boundaries.contains(element);
    }

    /// The non-blank lines of the code, comments included: [LineCounts#countLines(PsiElement)] of the declaration,
    /// or, for the initialization and the file class, the lines with something of its roots, each counted once.
    int lines() {
        if (!pieces) {
            return LineCounts.countLines(row);
        }
        final Lines lines = lineMarks();
        final BitSet all = (BitSet) lines.code.clone();
        all.or(lines.comments);
        return all.cardinality();
    }

    /// The lines that hold only comments, as [LineCounts#countCommentOnlyLines(PsiElement)].
    int commentOnlyLines() {
        if (!pieces) {
            return LineCounts.countCommentOnlyLines(row);
        }
        final Lines lines = lineMarks();
        final BitSet only = (BitSet) lines.comments.clone();
        only.andNot(lines.code);
        return only.cardinality();
    }

    /// The lines of the comments of the code, as [LineCounts#countCommentLines(PsiElement)]: each comment adds its own.
    int commentLines() {
        return pieces ? lineMarks().commentLines : LineCounts.countCommentLines(row);
    }

    /// The lines of the KDoc comments of the code, as [KotlinComments#docLines].
    int docLines() {
        return pieces ? lineMarks().docLines : KotlinComments.docLines(row);
    }

    /// The TODO items of the code.
    int todoItems(@NotNull CurrentFileCache cache) {
        if (!pieces) {
            return cache.todoItemsCount(row);
        }
        final int[] count = {0};
        for (final PsiElement root : roots) {
            count[0] += cache.todoItemsCount(root);
            root.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    if (skips(element)) {
                        count[0] -= cache.todoItemsCount(element);
                    } else {
                        super.visitElement(element);
                    }
                }
            });
        }
        return count[0];
    }

    // The lines of the roots with code and with comments, numbered from the line of the first root, and the lines of
    // the comments and of the KDoc comments, each comment counted whole
    private record Lines(BitSet code, BitSet comments, int commentLines, int docLines) {
    }

    private Lines lineMarks() {
        final BitSet code = new BitSet();
        final BitSet comments = new BitSet();
        final int[] commentLines = {0};
        final int[] docLines = {0};
        if (roots.isEmpty()) {
            return new Lines(code, comments, 0, 0);
        }
        final Cursor cursor = new Cursor(row.getContainingFile().getViewProvider().getContents(),
                roots.getFirst().getTextRange().getStartOffset());
        for (final PsiElement root : roots) {
            root.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    if (skips(element)) {
                        return;
                    }
                    final TextRange range = element.getTextRange();
                    if (element instanceof PsiComment comment) {
                        // a comment is counted whole, with what it holds (a KDoc has its sections and tags inside)
                        cursor.mark(range, comments);
                        final int lines = LineCounts.countLines(comment);
                        commentLines[0] += lines;
                        if (comment instanceof KDoc) {
                            docLines[0] += lines;
                        }
                    } else if (element.getFirstChild() == null) {
                        cursor.mark(range, element instanceof PsiWhiteSpace ? null : code);
                    } else {
                        super.visitElement(element);
                    }
                }
            });
        }
        return new Lines(code, comments, commentLines[0], docLines[0]);
    }

    // Goes through the text of the file, counting the line breaks ('\n', as in the PSI text) from where it started
    private static final class Cursor {

        private final CharSequence text;
        private int offset;
        private int line = 0;

        Cursor(CharSequence text, int offset) {
            this.text = text;
            this.offset = offset;
        }

        // Marks in `lines` (if any) each line of the range with a character that is not whitespace, after going to
        // its start over what lies between, which is not marked
        void mark(TextRange range, @Nullable BitSet lines) {
            moveTo(range.getStartOffset(), null);
            moveTo(range.getEndOffset(), lines);
        }

        private void moveTo(int end, @Nullable BitSet lines) {
            final int last = Math.min(end, text.length());
            for (; offset < last; offset++) {
                final char aChar = text.charAt(offset);
                if (aChar == '\n') {
                    line++;
                } else if (lines != null && aChar != ' ' && aChar != '\t' && aChar != '\r') {
                    lines.set(line);
                }
            }
        }
    }
}
