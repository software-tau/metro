package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiNameIdentifierOwner;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.UsageSearchContext;
import com.intellij.psi.util.PsiModificationTracker;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

/// The key that a run of the whole project gives an element, found without the run: its plain key ([FileRowKeys]), or
/// that key qualified ([RowKeys]) when another file of the project declares an element with the same one.
///
/// The other files are looked up in the word index, by a name that any file declaring the key has in its code, and
/// their rows are read as the run would. The class that Java sees of the functions of a Kotlin file has no name in the
/// code: the files with the same name are read, and those that have the one of the class in a string, as
/// `@file:JvmName` gives it. It is meant for a request of the user, not for a highlighting pass.
///
/// An element has a row only if some metric gives it a value, which that of an interface may not have. The keys for the
/// rows of a run ([#ofRows]) are those of a run of the project with the same metrics; without a run ([#of]), every
/// element of another file is taken for one with a row.
public final class ProjectRowKeys {

    private static final Logger LOG = Logger.getInstance(ProjectRowKeys.class);

    private ProjectRowKeys() {
    }

    /// The key of the row of the element in a run of the whole project. In a read action and in smart mode; it checks
    /// for cancellation at each file.
    ///
    /// @param element a declaration of the file with a row of the level, or the file, for the row of its functions
    /// @param plain   its key in [FileRowKeys]
    public static @NotNull String of(@NotNull PsiFile file, @NotNull MetricLevel level, @NotNull PsiElement element,
                                     @NotNull String plain) {
        final String key = find(file, level, element, plain, new Search(null));
        return key == null ? plain : key;
    }

    /// The keys that a run of the whole project gives the elements of some rows of a run of part of it, to write what
    /// is accepted in that run under the keys that a run of the project looks for.
    ///
    /// Outside the EDT and any read action: each element is looked for in a read action of its own, in smart mode,
    /// which it waits for ([SmartReadAction]). It checks for cancellation at each one.
    ///
    /// @param rows the keys of the rows by level; those of a package, a module, a file type or the project have no
    ///             other key
    /// @return by level, the key in the project of each row that has another one in the run; not a row whose key is not
    ///         known to differ: its element is gone, or the run does not know it (a snapshot). None for a run of the
    ///         whole project
    public static @NotNull Map<MetricLevel, Map<String, String>> ofRows(
            @NotNull Project project, @NotNull MetricsRun run,
            @NotNull Map<MetricLevel, ? extends Collection<String>> rows) {
        final Map<MetricLevel, Map<String, String>> keys = new EnumMap<>(MetricLevel.class);
        if (run.hasKeysOfProject()) {
            return keys;
        }
        final Search search = new Search(run.getCalculatedMetrics());
        rows.forEach((level, ofLevel) -> {
            final Map<String, String> found = new HashMap<>();
            for (final String row : ofLevel) {
                final SmartPsiElementPointer<?> pointer =
                        level.isAggregate() ? null : run.getResults(level).getElementPointerForMeasuredObject(row);
                final String key = pointer == null ? null : SmartReadAction.compute(project, () -> {
                    final PsiElement element = pointer.getElement();
                    final PsiFile file = element == null ? null : element.getContainingFile();
                    return file == null ? null : find(file, level, element, RowKeys.plain(row), search);
                });
                if (key != null && !key.equals(row)) {
                    found.put(row, key);
                }
            }
            if (!found.isEmpty()) {
                keys.put(level, found);
            }
        });
        return keys;
    }

    // What looking for several rows reads once, as many are of the same class or package; only while no code changes
    private static final class Search {

        private record Place(String word, String packageName) {
        }

        private final @Nullable Collection<Metric> metrics;
        private long modification = -1;
        private final Map<Place, List<PsiFile>> files = new HashMap<>();
        private final Map<PsiFile, Map<MetricLevel, Rows>> rows = new HashMap<>();

        // The metrics of the run whose rows are looked for; null to count every element as one with a row
        Search(@Nullable Collection<Metric> metrics) {
            this.metrics = metrics;
        }

        void refresh(Project project) {
            final long now = PsiModificationTracker.getInstance(project).getModificationCount();
            if (now != modification) {
                files.clear();
                rows.clear();
                modification = now;
            }
        }

        // The files of the package that a run measures among those with the word in their code
        List<PsiFile> filesWith(Project project, String word, String packageName) {
            return files.computeIfAbsent(new Place(word, packageName), place -> measured(project,
                    ProjectRowKeys.filesWith(project, word), packageName));
        }

        boolean hasRow(PsiFile file, MetricLevel level, String key) {
            return rows.computeIfAbsent(file, each -> new EnumMap<>(MetricLevel.class))
                    .computeIfAbsent(level, each -> new Rows(file, each, metrics)).has(key);
        }
    }

    // The rows of a level that a run with some metrics gives the elements of a file. The file is measured with one
    // metric after another only until the element asked for has a value, which most have with the first one
    private static final class Rows {

        private final PsiFile file;
        private final MetricLevel level;
        private final Set<String> declared;
        // those not calculated yet; null when every element has a row
        private final @Nullable Deque<Metric> left;
        private final MetricsRun measured = new MetricsRun();
        private final Set<String> keys = new HashSet<>();

        Rows(PsiFile file, MetricLevel level, @Nullable Collection<Metric> metrics) {
            this.file = file;
            this.level = level;
            declared = Set.copyOf(FileRowKeys.of(file, level).values());
            final List<Metric> ofLevel = metrics == null ? List.of()
                    : metrics.stream().filter(metric -> metric.getLevel() == level).toList();
            // the inputs are of the rest of the project, for metrics that every class has
            left = ofLevel.isEmpty() || ofLevel.stream().anyMatch(metric -> !metric.getInputs().isEmpty())
                    ? null : new ArrayDeque<>(ofLevel);
        }

        boolean has(String key) {
            if (!declared.contains(key)) {
                return false;
            }
            while (left != null && !keys.contains(key) && !left.isEmpty()) {
                measure(left.peek());
                left.remove();
                keys.addAll(List.of(measured.getResults(level).getMeasuredObjects()));
            }
            return left == null || keys.contains(key);
        }

        private void measure(Metric metric) {
            final RunContext context = new SimpleRunContext(file.getProject(), new AnalysisScope(file));
            try {
                final MetricPass pass = MetricPass.of(metric);
                pass.begin(measured, context);
                pass.processFile(file, FileElements.of(file));
                pass.end();
            } catch (RuntimeException | StackOverflowError | LinkageError e) {
                if (e instanceof ControlFlowException || e instanceof CancellationException
                        || e instanceof IndexNotReadyException) {
                    throw e;
                }
                // a run goes on without the metric too, and says so
                LOG.warn("Stau Metro could not compute " + metric.getId() + " for " + file.getName(), e);
            }
        }
    }

    private static List<PsiFile> measured(Project project, Collection<VirtualFile> files, String packageName) {
        final List<PsiFile> measured = new ArrayList<>();
        for (final VirtualFile file : files) {
            ProgressManager.checkCanceled();
            final PsiFile psi = file.isValid() ? PsiManager.getInstance(project).findFile(file) : null;
            if (psi != null && packageOf(psi).equals(packageName) && TraversedFiles.isTraversable(psi)) {
                measured.add(psi);
            }
        }
        return measured;
    }

    // Null if it cannot tell: it is not known where the element is, or there is no name to look for
    private static @Nullable String find(PsiFile file, MetricLevel level, PsiElement element, String plain,
                                         Search search) {
        search.refresh(file.getProject());
        final RowOrigin origin = RowOrigin.of(element);
        final List<PsiFile> candidates = filesDeclaring(file, element, plain, search);
        if (origin == null || candidates == null) {
            return null;
        }
        final Set<RowOrigin> origins = new LinkedHashSet<>();
        origins.add(origin);
        for (final PsiFile other : candidates) {
            ProgressManager.checkCanceled();
            if (!other.equals(file) && search.hasRow(other, level, plain)) {
                origins.add(RowOrigin.of(file.getProject(), other.getVirtualFile()));
            }
        }
        return origins.size() == 1 ? plain : RowKeys.qualified(plain, RowKeys.qualifiers(origins).get(origin));
    }

    // The files that may declare an element with the key; null if there is no name to look for
    private static @Nullable List<PsiFile> filesDeclaring(PsiFile file, PsiElement element, String plain,
                                                          Search search) {
        final Project project = file.getProject();
        if (element instanceof PsiFile) {
            final Set<VirtualFile> files = new LinkedHashSet<>(FilenameIndex.getVirtualFilesByName(file.getName(),
                    GlobalSearchScope.projectScope(project)));
            files.addAll(filesWith(project, StringUtil.getShortName(plain)));
            return measured(project, files, packageOf(file));
        }
        final String word = declaredWord(file, element, plain);
        return word == null ? null : search.filesWith(project, word, packageOf(file));
    }

    // In the code, where a class is declared, or in a string, where an annotation names that of a Kotlin file
    private static Collection<VirtualFile> filesWith(Project project, String word) {
        final Set<VirtualFile> files = new LinkedHashSet<>();
        PsiSearchHelper.getInstance(project).processCandidateFilesForText(GlobalSearchScope.projectScope(project),
                (short) (UsageSearchContext.IN_CODE | UsageSearchContext.IN_STRINGS), true, word, file -> {
                    files.add(file);
                    return true;
                });
        return files;
    }

    /// The name of the outermost declaration around the element, itself included, that is part of its key: of the class
    /// for its members, of the function for one of a Kotlin file. A name that the key does not have (the property that
    /// holds an object expression) may differ in the other file. `null` if there is none.
    private static @Nullable String declaredWord(PsiFile file, PsiElement element, String plain) {
        final String inPackage = plain.startsWith(packageOf(file) + '.')
                ? plain.substring(packageOf(file).length() + 1) : plain;
        final Set<String> wordsOfKey = new HashSet<>(
                // `Shop$1` is the first class without a name of `Shop`
                StringUtil.getWordsIn(inPackage.replace('$', ' ')));
        // a name may have the sign too
        wordsOfKey.addAll(StringUtil.getWordsIn(inPackage));
        String word = null;
        for (PsiElement each = element; each != null && !(each instanceof PsiFile); each = each.getParent()) {
            if (each instanceof PsiNameIdentifierOwner owner && owner.getNameIdentifier() != null
                    && owner.getName() != null) {
                // a Kotlin name in backticks may have several words
                for (final String part : StringUtil.getWordsIn(owner.getName())) {
                    if (wordsOfKey.contains(part)) {
                        word = part;
                        break;
                    }
                }
            }
        }
        return word;
    }

    private static String packageOf(PsiFile file) {
        return file instanceof PsiClassOwner owner ? owner.getPackageName() : "";
    }
}
