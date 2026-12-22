package stau.metro.metrics.psi;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.PsiTodoSearchHelper;
import com.intellij.psi.search.TodoItem;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/// Values that several metrics need about the file in progress (whether it has TODO items, the lines that only hold
/// comments, the constant expressions, and the Halstead counts and the complexity of its methods and classes), computed
/// once per file instead of once per metric and element. A run visits the files one after another and every metric
/// within each, so only the data of the current file is kept: when a different file is asked about, all of it is
/// dropped (and asking again about the earlier one computes it again), so that no PSI of earlier files stays
/// reachable. The file in progress is the one of the last question. The data is dropped too when PSI has changed
/// since it was computed ([FileInProgress]): a write action interrupts the read action of the file, which is then
/// processed again.
///
/// Every question reads PSI and the TODO index, so it comes from inside the read action of a computation, in smart
/// mode, in the thread of the run. Not thread-safe: the calculators of a run work in a single thread.
public final class CurrentFileCache {

    /// The cache of the run, created the first time a calculator asks for it (creating it takes no read action).
    /// Unlike most inputs it is not immutable: it forgets its data when the run moves to another file.
    public static final RunInput<CurrentFileCache> INPUT = RunInput.of("CurrentFileCache", CurrentFileCache::new);

    private final PsiTodoSearchHelper todoSearchHelper;
    private final Map<PsiClass, Integer> classCommentLines = new HashMap<>();
    private final Map<PsiMethod, Integer> methodCommentLines = new HashMap<>();
    private final Map<Class<?>, Map<PsiMethod, Object>> methodValues = new HashMap<>();
    private final Map<Class<?>, Map<PsiClass, Object>> classValues = new HashMap<>();
    private final FileInProgress currentFile = new FileInProgress();
    private Integer todoItemsInFile = null;
    private int[] todoStarts = null;
    private Integer fileCommentLines = null;
    private ConstantExpressions constantExpressions = null;

    private CurrentFileCache(@NotNull RunContext context) {
        todoSearchHelper = PsiTodoSearchHelper.getInstance(context.getProject());
    }

    /// The TODO items the platform counts in the whole file; asked once per file.
    public int todoItemsInFile(@NotNull PsiFile file) {
        enter(file);
        if (todoItemsInFile == null) {
            todoItemsInFile = todoSearchHelper.getTodoItemsCount(file);
        }
        return todoItemsInFile;
    }

    /// Whether the platform finds any TODO item in the file.
    public boolean hasTodoItems(@NotNull PsiFile file) {
        return todoItemsInFile(file) > 0;
    }

    /// The TODO items inside the text range of the element (the whole file for a file); 0 without asking when its
    /// file has none. The items of the file are asked once and kept as sorted offsets; the range is read each time.
    public int todoItemsCount(@NotNull PsiElement element) {
        final PsiFile file = element.getContainingFile();
        if (!hasTodoItems(file)) {
            return 0;
        }
        final TextRange range = element.getTextRange();
        return countStartingIn(todoStarts(file), range.getStartOffset(), range.getEndOffset());
    }

    /// The TODO items of the element that are its own: those inside its text range that no element inside it with a
    /// row of its own holds (`hasRow` tells those elements; a nested class, say). Each item is owned by the innermost
    /// element with a row around it, so that the rows of one kind add every item once. 0 without asking when the
    /// file has none.
    public int ownTodoItemsCount(@NotNull PsiElement element, @NotNull Predicate<PsiElement> hasRow) {
        final PsiFile file = element.getContainingFile();
        if (!hasTodoItems(file)) {
            return 0;
        }
        final int[] starts = todoStarts(file);
        final TextRange range = element.getTextRange();
        int count = 0;
        final int end = lowerBound(starts, range.getEndOffset());
        for (int i = lowerBound(starts, range.getStartOffset()); i < end; i++) {
            if (isOwner(element, file.findElementAt(starts[i]), hasRow)) {
                count++;
            }
        }
        return count;
    }

    // whether the element is the innermost element with a row around the leaf, the element counting as one
    private static boolean isOwner(PsiElement element, PsiElement leaf, Predicate<PsiElement> hasRow) {
        for (PsiElement e = leaf; e != null && !(e instanceof PsiFile); e = e.getParent()) {
            if (e == element) {
                return true;
            }
            if (hasRow.test(e)) {
                return false;
            }
        }
        return false;
    }

    /// [LineCounts#countCommentOnlyLines(PsiElement)] of the file, computed once.
    public int commentOnlyLines(@NotNull PsiFile file) {
        enter(file);
        if (fileCommentLines == null) {
            fileCommentLines = LineCounts.countCommentOnlyLines(file);
        }
        return fileCommentLines;
    }

    /// The comment-only lines of the class that are not inside its inner classes, computed once per class.
    public int commentOnlyLinesWithoutInnerClasses(@NotNull PsiClass aClass) {
        enter(aClass.getContainingFile());
        return classCommentLines.computeIfAbsent(aClass, c -> {
            final Set<PsiClass> innerClasses = Set.of(c.getInnerClasses());
            return LineCounts.countCommentOnlyLines(c, innerClasses::contains);
        });
    }

    /// [LineCounts#countCommentOnlyLines(PsiElement)] of the method, computed once per method.
    public int commentOnlyLines(@NotNull PsiMethod method) {
        enter(method.getContainingFile());
        return methodCommentLines.computeIfAbsent(method, LineCounts::countCommentOnlyLines);
    }

    /// The answers about constant expressions of the code of the file, which remember the constants already followed.
    /// To be used while the file is in progress: a caller asks for them again for each element, and does not keep them.
    public @NotNull ConstantExpressions constantExpressions(@NotNull PsiFile file) {
        enter(file);
        if (constantExpressions == null) {
            constantExpressions = new ConstantExpressions();
        }
        return constantExpressions;
    }

    /// A value of the method that several metrics need (the counts of the quality criteria profiles, say), computed
    /// by `compute` the first time and kept while the method's file is in progress. The values are told apart by their
    /// type, so one type holds one kind of value.
    public <T> T methodValue(@NotNull PsiMethod method, @NotNull Class<T> type, @NotNull Function<PsiMethod, T> compute) {
        enter(method.getContainingFile());
        return type.cast(methodValues.computeIfAbsent(type, t -> new HashMap<>()).computeIfAbsent(method, compute::apply));
    }

    /// A value of the class that several metrics need (the Halstead counts of its code, say), computed by `compute`
    /// the first time and kept while the class's file is in progress. The values are told apart by their type, so one
    /// type holds one kind of value.
    public <T> T classValue(@NotNull PsiClass aClass, @NotNull Class<T> type, @NotNull Function<PsiClass, T> compute) {
        enter(aClass.getContainingFile());
        return type.cast(classValues.computeIfAbsent(type, t -> new HashMap<>()).computeIfAbsent(aClass, compute::apply));
    }

    // The start offsets of the items of the file, sorted; asked once per file (the file has items)
    private int[] todoStarts(PsiFile file) {
        enter(file);
        if (todoStarts == null) {
            final TodoItem[] items = todoSearchHelper.findTodoItems(file);
            Arrays.sort(items, (a, b) -> Integer.compare(a.getTextRange().getStartOffset(), b.getTextRange().getStartOffset()));
            todoStarts = new int[items.length];
            for (int i = 0; i < items.length; i++) {
                todoStarts[i] = items[i].getTextRange().getStartOffset();
            }
        }
        return todoStarts;
    }

    // items that start in [start, end); starts is sorted
    private static int countStartingIn(int[] starts, int start, int end) {
        return lowerBound(starts, end) - lowerBound(starts, start);
    }

    private static int lowerBound(int[] sorted, int value) {
        int lo = 0, hi = sorted.length;
        while (lo < hi) {
            final int mid = (lo + hi) >>> 1;
            if (sorted[mid] < value) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    // only the data of the file in progress is kept, so no PSI of earlier files stays reachable
    private void enter(PsiFile file) {
        if (currentFile.enter(file)) {
            todoItemsInFile = null;
            todoStarts = null;
            fileCommentLines = null;
            constantExpressions = null;
            classCommentLines.clear();
            methodCommentLines.clear();
            methodValues.clear();
            classValues.clear();
        }
    }
}
