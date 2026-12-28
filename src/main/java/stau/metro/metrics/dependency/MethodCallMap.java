package stau.metro.metrics.dependency;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.*;
import com.intellij.psi.impl.light.LightMemberReference;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import stau.metro.core.LanguageSupport;
import stau.metro.core.RunInput;
import stau.metro.metrics.psi.SuperMethods;
import stau.metro.metrics.psi.TestSources;

import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/// Counts the calls of each method, for the three Number of times called metrics (all, from tests, from production
/// code). A call is a reference to the method from a code file of the project (documentation comments, imports and
/// files that hold no code do not count); the search covers the whole project, not only the analysed scope. The access
/// to a property that Kotlin code writes in place of an accessor is a call of it too: `a.x` of `getX()`, `a.x = 1` of
/// `setX(1)`, and a compound assignment (`a.x += 1`, `a.x++`) of both.
///
/// A call is kept as a long key (file index and offset), not as a `PsiReference`, which would retain the syntax tree
/// of its file for the whole run. A method keeps its own calls and refers to those of its ancestors (those in the
/// project), which it shares with every other method that overrides them: a copy of them in each override grew with
/// the calls times the overrides (40 MB for an interface with 2,000 calls and 300 implementations). Its counts are the
/// sizes of the union, so a call through several paths counts once. The calls and counts of a method are worked out
/// the first time and kept for the whole run, whichever file is in progress.
///
/// Each query searches the references of the method (and of its ancestors) inside the read action of the
/// computation, in the thread of the run, and checks the cancellation of the run's indicator. Not thread-safe.
public class MethodCallMap {

    /// The map of the run. Creating it takes no read action; the three Number of times called calculators get it
    /// lazily with `context.get(MethodCallMap.INPUT)`, and the searches are done by the queries, in smart mode.
    public static final RunInput<MethodCallMap> INPUT = RunInput.of("MethodCallMap", context -> new MethodCallMap());

    /// The calls of a method: its own (the references to it), as arrays of distinct keys, and the [Calls] of the
    /// ancestors whose calls it also counts, shared, not copied. As a `Calls` only refers to those made before it, they
    /// form no cycle. The three counts are the sizes of the union over this one and every ancestor reached, worked out
    /// the first time one is asked.
    static final class Calls {
        private static final long[] NONE = {};

        private final long[] all;
        private final long[] test;
        private final long[] product;
        private final List<Calls> ancestors;
        private int allCount = -1;
        private int testCount;
        private int productCount;

        Calls(@NotNull Set<Long> all, @NotNull Set<Long> test, @NotNull Set<Long> product) {
            this(keys(all), keys(test), keys(product), List.of());
        }

        private Calls(long[] all, long[] test, long[] product, List<Calls> ancestors) {
            this.all = all;
            this.test = test;
            this.product = product;
            this.ancestors = ancestors;
        }

        /// These own calls with those of the ancestors, which are kept by reference; this one if there are none.
        @NotNull Calls withAncestors(@NotNull List<Calls> ancestorCalls) {
            return ancestorCalls.isEmpty() ? this : new Calls(all, test, product, List.copyOf(ancestorCalls));
        }

        int countAll() {
            count();
            return allCount;
        }

        int countTest() {
            count();
            return testCount;
        }

        int countProduct() {
            count();
            return productCount;
        }

        private void count() {
            if (allCount >= 0) {
                return;
            }
            // this one and every ancestor reached, each once: a diamond reaches an ancestor through two paths
            final Set<Calls> reached = Collections.newSetFromMap(new IdentityHashMap<>());
            final Deque<Calls> pending = new ArrayDeque<>(List.of(this));
            while (!pending.isEmpty()) {
                final Calls calls = pending.pop();
                if (reached.add(calls)) {
                    pending.addAll(calls.ancestors);
                }
            }
            final int test = distinct(reached, calls -> calls.test);
            final int product = distinct(reached, calls -> calls.product);
            final int all = distinct(reached, calls -> calls.all);
            testCount = test;
            productCount = product;
            allCount = all;   // last: it is what says that the counts are worked out
        }

        // The number of distinct keys in the arrays of the given kind; a temporary array, sorted, with no boxing
        private static int distinct(Collection<Calls> reached, Function<Calls, long[]> kind) {
            int size = 0;
            long[] only = NONE;
            for (Calls calls : reached) {
                final long[] keys = kind.apply(calls);
                if (keys.length > 0) {
                    size += keys.length;
                    only = keys;
                }
            }
            if (size == only.length) {
                return size;   // one array at most, whose keys are distinct
            }
            final long[] union = new long[size];
            int filled = 0;
            for (Calls calls : reached) {
                final long[] keys = kind.apply(calls);
                System.arraycopy(keys, 0, union, filled, keys.length);
                filled += keys.length;
            }
            Arrays.sort(union);
            int count = 0;
            for (int i = 0; i < union.length; i++) {
                if (i == 0 || union[i] != union[i - 1]) {
                    count++;
                }
            }
            return count;
        }

        private static long[] keys(Set<Long> keys) {
            return keys.isEmpty() ? NONE : keys.stream().mapToLong(Long::longValue).toArray();
        }
    }

    // the sets of a method being filled by the threads of a search
    private record Concurrent(Set<Long> all, Set<Long> test, Set<Long> product) {
    }

    // the calls of each method, which refer to those of its ancestors, and the direct ones (just the references to the
    // method itself); also those of the declarations that Java does not see as a method (#countCalls(PsiElement,
    // Function))
    private final Map<SmartPsiElementPointer<? extends PsiElement>, Calls> callsPerMethod = new HashMap<>(1024);
    private final Map<SmartPsiElementPointer<? extends PsiElement>, Calls> directPerMethod = new HashMap<>(1024);
    // At most this many methods are searched together. A batch runs whole inside the read action of the file that asks
    // first, and an unbounded one (remove, toString, equals... ~400 methods in the benchmark corpus, with several such
    // names asked by one file) held it for seconds; a chunk of this size takes about a tenth of a second
    static final int MAX_BATCH = 32;
    // written by the threads of a search, hence concurrent
    private final Map<VirtualFile, Integer> fileIndices = new ConcurrentHashMap<>();
    private final AtomicInteger fileCount = new AtomicInteger();

    /// The distinct calls to the method, directly or through the methods it overrides.
    public int countCalls(PsiMethod method) {
        return callsOf(method).countAll();
    }

    /// The part of [#countCalls] that comes from test files.
    public int countTestCalls(PsiMethod method) {
        return callsOf(method).countTest();
    }

    /// The part of [#countCalls] that comes from production files. A call from a file that is neither test nor
    /// production counts in the total only.
    public int countProductCalls(PsiMethod method) {
        return callsOf(method).countProduct();
    }

    /// The distinct calls to a declaration of another language that Java does not see as a method (no `PsiMethod`
    /// stands for it: a Kotlin function or constructor that the light classes leave out), or that it sees with a name
    /// that its own language does not use (`@JvmName`), directly or through the declarations it overrides, as
    /// [#countCalls(PsiMethod)] does for a method. `supers` gives the declarations that one overrides directly: a
    /// `PsiMethod`, whose calls are those of [#countCalls(PsiMethod)], or another declaration of the kind, which is
    /// asked in turn; those outside the project are left out. The direct calls are the references that
    /// `ReferencesSearch` finds for the declaration in the project and those that its language knows that it does not
    /// ([LanguageSupport#processMissedCalls]).
    public int countCalls(@NotNull PsiElement declaration,
                          @NotNull Function<PsiElement, List<? extends PsiElement>> supers) {
        return callsOf(declaration, supers).countAll();
    }

    /// The part of [#countCalls(PsiElement, Function)] that comes from test files.
    public int countTestCalls(@NotNull PsiElement declaration,
                              @NotNull Function<PsiElement, List<? extends PsiElement>> supers) {
        return callsOf(declaration, supers).countTest();
    }

    /// The part of [#countCalls(PsiElement, Function)] that comes from production files.
    public int countProductCalls(@NotNull PsiElement declaration,
                                 @NotNull Function<PsiElement, List<? extends PsiElement>> supers) {
        return callsOf(declaration, supers).countProduct();
    }

    private Calls callsOf(PsiElement declaration, Function<PsiElement, List<? extends PsiElement>> supers) {
        return callsOf(declaration, supers, new HashSet<>());
    }

    // The calls of a declaration that is no PsiMethod, with those of the declarations it overrides. `visiting` holds
    // the declarations whose ancestors are being merged, shared with the PsiMethod ones, so that broken code with a
    // cycle in the hierarchy ends: a declaration met again counts with its own calls only, and that result is not
    // kept. The declarations between the two meetings are kept with a result that lacks the cut part, so in broken
    // code a count can depend on which declaration of the cycle is asked first
    private Calls callsOf(PsiElement declaration, Function<PsiElement, List<? extends PsiElement>> supers,
                          Set<PsiElement> visiting) {
        if (declaration instanceof PsiMethod method) {
            return callsOf(method, visiting);
        }
        final SmartPsiElementPointer<PsiElement> pointer =
                SmartPointerManager.getInstance(declaration.getProject()).createSmartPsiElementPointer(declaration);
        Calls calls = callsPerMethod.get(pointer);
        if (calls == null) {
            Calls direct = directPerMethod.get(pointer);
            if (direct == null) {
                direct = searchDeclarationCalls(declaration);
                directPerMethod.put(pointer, direct);
            }
            if (!visiting.add(declaration)) {
                return direct;
            }
            final List<Calls> ancestors = new ArrayList<>();
            for (final PsiElement ancestor : supers.apply(declaration)) {
                if (declaration.getManager().isInProject(ancestor)) {
                    ancestors.add(callsOf(ancestor, supers, visiting));
                }
            }
            visiting.remove(declaration);
            calls = direct.withAncestors(ancestors);
            callsPerMethod.put(pointer, calls);
        }
        return calls;
    }

    // The references to the declaration in the project; nothing is kept if the search is cancelled half way
    private Calls searchDeclarationCalls(PsiElement declaration) {
        final Set<Long> all = ConcurrentHashMap.newKeySet();
        final Set<Long> test = ConcurrentHashMap.newKeySet();
        final Set<Long> product = ConcurrentHashMap.newKeySet();
        final GlobalSearchScope scope = GlobalSearchScope.projectScope(declaration.getProject());
        final Processor<PsiReference> consumer = reference -> {
            ProgressManager.checkCanceled();
            countCall(reference, all, test, product);
            return true;
        };
        ReferencesSearch.search(declaration, scope).forEach(consumer);
        LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()
                .forEach(support -> support.processMissedCalls(declaration, scope, consumer));
        return new Calls(all, test, product);
    }

    private Calls callsOf(PsiMethod method) {
        return callsOf(method, new HashSet<>());
    }

    // `visiting` holds the methods whose ancestors are being merged, so that broken code with a cycle in the
    // hierarchy (class A extends B, class B extends A) ends: a method met again counts with its own calls only, and
    // that result is not kept. The methods between the two meetings are kept with a result that lacks the cut part,
    // so in broken code a count can depend on which method of the cycle is asked first
    private Calls callsOf(PsiMethod method, Set<PsiElement> visiting) {
        final SmartPointerManager manager = SmartPointerManager.getInstance(method.getProject());
        final SmartPsiElementPointer<PsiMethod> pointer = manager.createSmartPsiElementPointer(method);
        // get and put, not computeIfAbsent: calculateCalls calls callsOf again for the super methods, and a nested
        // insertion makes HashMap.computeIfAbsent throw ConcurrentModificationException
        Calls calls = callsPerMethod.get(pointer);
        if (calls == null) {
            if (!visiting.add(method)) {
                return directCalls(method);
            }
            calls = calculateCalls(method, visiting);
            visiting.remove(method);
            callsPerMethod.put(pointer, calls);
        }
        return calls;
    }

    private Calls calculateCalls(final PsiMethod method, final Set<PsiElement> visiting) {
        final Calls direct = directCalls(method);
        final List<Calls> ancestors = new ArrayList<>();
        for (final PsiMethod ancestorMethod : SuperMethods.of(method)) {
            if (!method.getManager().isInProject(ancestorMethod)) {
                // calls to JDK or library methods (Object.toString(), Runnable.run()...) say nothing about this one
                continue;
            }
            ancestors.add(callsOf(ancestorMethod, visiting));
        }
        return direct.withAncestors(ancestors);
    }

    /// The references to the method itself. They are searched together with up to [#MAX_BATCH] - 1 other project
    /// methods of that name whose calls are not known yet (see [BatchedReferenceSearch]); each one keeps its own set,
    /// which does not depend on the methods it was searched with. The accessors that Java sees of a Kotlin property are
    /// not among the others ([AccessorProperties#isOfAProperty]): they have no row, so only a method that overrides one
    /// asks for its calls, and their search resolves every name of the Kotlin files that is that of the property.
    private Calls directCalls(final PsiMethod method) {
        final SmartPointerManager manager = SmartPointerManager.getInstance(method.getProject());
        final SmartPsiElementPointer<PsiMethod> pointer = manager.createSmartPsiElementPointer(method);
        Calls calls = directPerMethod.get(pointer);
        if (calls == null) {
            final Set<PsiMethod> targets = new LinkedHashSet<>();
            targets.add(method);   // also a method that the short names cache does not return
            final GlobalSearchScope scope = GlobalSearchScope.projectScope(method.getProject());
            final PsiShortNamesCache names = PsiShortNamesCache.getInstance(method.getProject());
            for (PsiMethod other : names.getMethodsByName(method.getName(), scope)) {
                if (targets.size() >= MAX_BATCH) {
                    break;
                }
                if (!AccessorProperties.isOfAProperty(other)
                        && !directPerMethod.containsKey(manager.createSmartPsiElementPointer(other))) {
                    targets.add(other);
                }
            }
            searchDirectCalls(targets);
            calls = directPerMethod.get(pointer);
        }
        return calls;
    }

    // Nothing is kept if the search is cancelled half way: a partial set would give lower counts the next time
    private void searchDirectCalls(final Set<PsiMethod> targets) {
        final Project project = targets.iterator().next().getProject();
        final Map<PsiMethod, Processor<? super PsiReference>> consumers = new LinkedHashMap<>();
        final Map<PsiMethod, Concurrent> sets = new HashMap<>();
        for (PsiMethod target : targets) {
            final Concurrent three = new Concurrent(ConcurrentHashMap.newKeySet(), ConcurrentHashMap.newKeySet(),
                    ConcurrentHashMap.newKeySet());
            sets.put(target, three);
            consumers.put(target, reference -> {
                ProgressManager.checkCanceled();
                countCall(reference, three.all(), three.test(), three.product());
                return true;
            });
        }
        BatchedReferenceSearch.search(consumers, GlobalSearchScope.projectScope(project));

        final SmartPointerManager manager = SmartPointerManager.getInstance(project);
        sets.forEach((target, three) -> directPerMethod.put(manager.createSmartPsiElementPointer(target),
                new Calls(three.all(), three.test(), three.product())));
    }

    private void countCall(PsiReference reference, Set<Long> allCalls, Set<Long> testCalls, Set<Long> productCalls) {
        final PsiElement element = reference.getElement();

        // the super() that a constructor or a class does not write: in Kotlin, an element without text
        if (element.getTextLength() == 0 || reference instanceof LightMemberReference) {
            return;
        }
        // a name in the text of a literal (getMethod("name")), or the value of an annotation (@A(1), @A(name = 1))
        if (element instanceof PsiLanguageInjectionHost || element instanceof PsiNameValuePair) {
            return;
        }
        if (PsiTreeUtil.getParentOfType(element, PsiDocCommentBase.class, PsiImportStatementBase.class) != null) {
            return; // {@link}, @see, KDoc, a static import...: they name the method, they do not call it
        }
        for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            if (support.namesWithoutUsing(element)) {
                return; // an import of another language (Kotlin...), which is no PsiImportStatementBase
            }
        }

        // by the file, which a call at the top level of a Kotlin file needs, or by an enclosing PsiClass, which a
        // JSP scriptlet has (in a synthetic class) although its file is no PsiClassOwner
        final PsiFile file = element.getContainingFile();
        if (!(file instanceof PsiClassOwner) && PsiTreeUtil.getParentOfType(element, PsiClass.class) == null) {
            return; // a reference from a file that holds no code (an XML descriptor...) is not a call
        }
        final long key = keyOf(reference);
        allCalls.add(key);
        if (TestSources.isTest(file)) {
            testCalls.add(key);
        } else if (TestSources.isProduction(file)) {
            productCalls.add(key);
        }
    }

    // The file of the reference, numbered in order of appearance, in the high half; its offset in the low half
    private long keyOf(PsiReference reference) {
        final PsiElement element = reference.getElement();
        final VirtualFile file = element.getContainingFile().getOriginalFile().getVirtualFile();
        final int fileIndex = file == null ? -1 : fileIndices.computeIfAbsent(file, f -> fileCount.getAndIncrement());
        final int offset = element.getTextRange().getStartOffset() + reference.getRangeInElement().getStartOffset();
        return ((long) fileIndex << 32) | offset;
    }
}
