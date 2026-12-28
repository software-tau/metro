package stau.metro.metrics.dependency;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.ContributedReferenceHost;
import com.intellij.psi.HintedReferenceHost;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiPolyVariantReference;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceService;
import com.intellij.psi.ReferenceRange;
import com.intellij.psi.ResolveResult;
import com.intellij.psi.search.DelegatingGlobalSearchScope;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.PsiSearchRequest;
import com.intellij.psi.search.QuerySearchRequest;
import com.intellij.psi.search.RequestResultProcessor;
import com.intellij.psi.search.SearchRequestCollector;
import com.intellij.psi.search.SearchSession;
import com.intellij.psi.search.SingleTargetRequestResultProcessor;
import com.intellij.psi.search.UsageSearchContext;
import com.intellij.psi.search.searches.MethodReferencesSearch;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.JavaPsiRecordUtil;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtilCore;
import com.intellij.util.ExceptionUtil;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/// The `ReferencesSearch` of several methods (the ones that share a name) in one go. Each method gets
/// the references that `ReferencesSearch.search(method, scope)` would give it, but the standard word request of every
/// method (the platform's `SingleTargetRequestResultProcessor`) is merged into one request per word: each occurrence
/// of the name in the text is taken once for all the methods, instead of once per method. The requests of the other
/// searchers (constructors, accessors, Kotlin, annotation attributes, non-physical copies...) pass unchanged, routed to
/// the consumer of their method. Design: docs/plans/2026-11-23-times-called-una-pasada.md.
///
/// An accessor gets, besides, the references that name its property (`a.x` in Kotlin, for `getX()`), which
/// `ReferencesSearch` does not give: the names of [AccessorProperties] are searched in the files of the registered
/// languages other than Java ([LanguageSupport#mayHandle]), also once for all the methods. A compound assignment
/// (`a.x += 1`) has two references there, one to the getter and one to the setter. The accessor of a record component
/// has the name of its property, but the reference of Kotlin (`r.c`) denies being to an accessor that the record
/// writes, so what it resolves to is asked ([#isReferenceTo]).
///
/// A constructor gets, besides, the calls to it that `ReferencesSearch` does not give in those files: the ones that a
/// class of Kotlin makes in its header or in its own constructors (`class B : A(1)`, `super(1)`, `this(1)`,
/// `object : A(1)`). `MethodReferencesSearch` finds them, some of them for the second time, so a consumer can get two
/// references at the same place.
///
/// Every method gets, besides, the calls that its language knows the platform does not give
/// ([LanguageSupport#processMissedCalls]).
///
/// The consumers are called from several threads at once, so they must be thread-safe.
final class BatchedReferenceSearch {

    // `byProperty`: the word is the name of the property of the target, not that of the target
    private record Entry(PsiMethod target, boolean byProperty, GlobalSearchScope scope,
                         Processor<? super PsiReference> consumer) {
    }

    private record WordKey(String word, short context, boolean caseSensitive) {
    }

    private static final Logger LOG = Logger.getInstance(BatchedReferenceSearch.class);

    private BatchedReferenceSearch() {
    }

    // The requests are passed on as they are, through the searchWord without a target, deprecated: the one with a
    // target narrows the scope again with the code usage scope optimizers of that target (the compiler reference
    // index), which the request already went through, and in a merged request would cut the files of the others
    @SuppressWarnings("deprecation")
    static void search(@NotNull Map<PsiMethod, Processor<? super PsiReference>> consumers,
                       @NotNull GlobalSearchScope scope) {
        if (consumers.isEmpty()) {
            return;
        }
        final PsiMethod first = consumers.keySet().iterator().next();
        final SearchSession session = new SearchSession(consumers.keySet().toArray(PsiElement.EMPTY_ARRAY));
        final SearchRequestCollector rest = new SearchRequestCollector(session);
        final Map<WordKey, List<Entry>> merged = new LinkedHashMap<>();
        final PsiSearchHelper helper = PsiSearchHelper.getInstance(first.getProject());
        final List<LanguageSupport> languages = LanguageSupport.EXTENSION_POINT_NAME.getExtensionList();
        final GlobalSearchScope otherLanguages = new DelegatingGlobalSearchScope(scope) {
            @Override
            public boolean contains(@NotNull VirtualFile file) {
                return super.contains(file) && languages.stream().anyMatch(language -> language.mayHandle(file));
            }
        };

        consumers.forEach((target, consumer) -> {
            final SearchRequestCollector top = new SearchRequestCollector(session);
            ReferencesSearch.searchOptimized(target, scope, false, top, consumer);
            if (target.isConstructor() && !languages.isEmpty()) {
                MethodReferencesSearch.searchOptimized(target, otherLanguages.intersectWith(helper.getUseScope(target)),
                        true, top, consumer);
            }
            languages.forEach(language -> language.processMissedCalls(target, scope, consumer));
            final RequestResultProcessor single = new SingleTargetRequestResultProcessor(target);
            // with the queries that a query asks for, as the platform does
            final Deque<QuerySearchRequest> pending = new ArrayDeque<>(top.takeQueryRequests());
            while (!pending.isEmpty()) {
                final QuerySearchRequest query = pending.removeFirst();
                query.runQuery();
                final Processor<? super PsiReference> queryConsumer = query.processor;
                final SearchRequestCollector nested = query.collector;
                pending.addAll(nested.takeQueryRequests());
                nested.takeCustomSearchActions().forEach(action -> rest.searchCustom(p -> action.process(queryConsumer)));
                for (PsiSearchRequest request : nested.takeSearchRequests()) {
                    if (request.searchScope instanceof GlobalSearchScope global && request.processor.equals(single)) {
                        merged.computeIfAbsent(new WordKey(request.word, request.searchContext, request.caseSensitive),
                                k -> new ArrayList<>()).add(new Entry(target, false, global, queryConsumer));
                    } else {
                        rest.searchWord(request.word, request.searchScope, request.searchContext, request.caseSensitive,
                                new RoutingProcessor(request.processor, queryConsumer));
                    }
                }
            }
            final List<String> properties = languages.isEmpty() ? List.of() : AccessorProperties.namesOf(target);
            if (!properties.isEmpty()
                    && otherLanguages.intersectWith(helper.getUseScope(target)) instanceof GlobalSearchScope accesses) {
                for (final String property : properties) {
                    merged.computeIfAbsent(new WordKey(property, UsageSearchContext.IN_CODE, true),
                            k -> new ArrayList<>()).add(new Entry(target, true, accesses, consumer));
                }
            }
        });
        merged.forEach((key, entries) -> {
            final GlobalSearchScope union = GlobalSearchScope.union(entries.stream().map(Entry::scope).distinct().toList());
            rest.searchWord(key.word(), union, key.context(), key.caseSensitive(), new MultiTargetProcessor(entries));
        });
        helper.processRequests(rest, reference -> true);
    }

    /// Processes the occurrences of a word, but those whose names overflow the stack.
    ///
    /// Resolving a Kotlin name inside an expression of thousands of operands can overflow the stack. The occurrences of
    /// the word in that top-level declaration are then left out, with a warning, and the others count: a property that
    /// only shares its name with an accessor must not take the calls of the accessor away.
    private static final class Overflows {
        private final Set<PsiElement> overflowed = ConcurrentHashMap.newKeySet();

        boolean process(PsiElement element, BooleanSupplier processing) {
            try {
                return processing.getAsBoolean();
            } catch (RuntimeException | StackOverflowError e) {
                if (!ExceptionUtil.causedBy(e, StackOverflowError.class)) {
                    throw e;
                }
                if (overflowed.add(topLevelDeclaration(element))) {
                    LOG.warn("The calls written in a declaration of " + PsiUtilCore.getVirtualFile(element)
                            + " are not counted: resolving its names overflowed the stack");
                }
                return true;
            }
        }

        /// Whether a name of the declaration that holds the element overflowed the stack before.
        boolean contains(PsiElement element) {
            return !overflowed.isEmpty() && overflowed.contains(topLevelDeclaration(element));
        }

        // The child of the file that holds the element
        private static PsiElement topLevelDeclaration(PsiElement element) {
            return PsiTreeUtil.findFirstParent(element, false,
                    parent -> parent instanceof PsiFile || parent.getParent() instanceof PsiFile);
        }
    }

    /// The work of `SingleTargetRequestResultProcessor` for all the targets of a word at once: the references at an
    /// occurrence are taken once and each is tested against every target whose scope has the file.
    ///
    /// The search passes here every element around the word. In an expression of thousands of operands, those around
    /// each name are the same thousands, and each one goes up to the file when it is asked for its references: a long
    /// element without any is asked once.
    private static final class MultiTargetProcessor extends RequestResultProcessor {
        private static final int LONG_TEXT = 1_000;

        private final List<Entry> entries;
        private final Set<PsiElement> withoutReferences = ConcurrentHashMap.newKeySet();
        private final Map<VirtualFile, List<Entry>> liveByFile = new ConcurrentHashMap<>();
        private final Overflows overflows = new Overflows();

        MultiTargetProcessor(List<Entry> entries) {
            super(entries.toArray());
            this.entries = entries;
        }

        private List<Entry> live(VirtualFile file) {
            if (file == null) {
                return entries;
            }
            return liveByFile.computeIfAbsent(file, f -> entries.stream().filter(e -> e.scope().contains(f)).toList());
        }

        @Override
        public boolean processTextOccurrence(@NotNull PsiElement element, int offsetInElement,
                                             @NotNull Processor<? super PsiReference> ignored) {
            if (withoutReferences.contains(element)) {
                return true;
            }
            final List<Entry> live = live(PsiUtilCore.getVirtualFile(element));
            if (live.isEmpty()) {
                return true;
            }
            return overflows.process(element, () -> {
                processReferences(element, offsetInElement, live);
                return true;
            });
        }

        private void processReferences(PsiElement element, int offsetInElement, List<Entry> live) {
            final List<PsiReference> references = PsiReferenceService.getService()
                    .getReferences(element, new PsiReferenceService.Hints(null, offsetInElement));
            if (references.isEmpty() && element.getTextLength() > LONG_TEXT && !dependOnTheOffset(element)) {
                withoutReferences.add(element);
                return;
            }
            for (PsiReference reference : references) {
                ProgressManager.checkCanceled();
                if (!ReferenceRange.containsOffsetInElement(reference, offsetInElement)) {
                    continue;
                }
                // asked only of an element with a reference: the search passes here every element around the word too
                if (overflows.contains(element)) {
                    return;
                }
                Set<String> resolved = null;
                for (Entry entry : live) {
                    if (!entry.target().isValid()) {
                        continue;
                    }
                    // most of the names that are that of the property are of a property of Kotlin or of a local
                    // variable: one look at what they resolve to discards them for all the targets
                    if (entry.byProperty()) {
                        if (resolved == null) {
                            resolved = resolvedNames(reference);
                        }
                        if (!resolved.contains(entry.target().getName())) {
                            continue;
                        }
                    }
                    if (isReferenceTo(reference, entry.target())) {
                        entry.consumer().process(reference);
                    }
                }
            }
        }

        // Whether the element can have references at one place of its text and say that it has none at another
        private static boolean dependOnTheOffset(PsiElement element) {
            return element instanceof ContributedReferenceHost || element instanceof HintedReferenceHost;
        }

        private static Set<String> resolvedNames(PsiReference reference) {
            final Set<String> names = new HashSet<>();
            if (reference instanceof PsiPolyVariantReference access) {
                for (final ResolveResult result : access.multiResolve(false)) {
                    if (result.getElement() instanceof PsiNamedElement named) {
                        names.add(named.getName());
                    }
                }
            } else if (reference.resolve() instanceof PsiNamedElement named) {
                names.add(named.getName());
            }
            return names;
        }

        private static boolean isReferenceTo(PsiReference reference, PsiMethod target) {
            if (reference.isReferenceTo(target)) {
                return true;
            }
            if (!(reference instanceof PsiPolyVariantReference access)
                    || JavaPsiRecordUtil.getRecordComponentForAccessor(target) == null) {
                return false;
            }
            for (final ResolveResult result : access.multiResolve(false)) {
                if (target.equals(result.getElement())) {
                    return true;
                }
            }
            return false;
        }
    }

    /// Hands the results of a request of the platform to the consumer of the method that asked for it.
    private static final class RoutingProcessor extends RequestResultProcessor {
        private final RequestResultProcessor delegate;
        private final Processor<? super PsiReference> consumer;
        private final Overflows overflows = new Overflows();

        RoutingProcessor(RequestResultProcessor delegate, Processor<? super PsiReference> consumer) {
            super(delegate, consumer);
            this.delegate = delegate;
            this.consumer = consumer;
        }

        @Override
        public boolean processTextOccurrence(@NotNull PsiElement element, int offsetInElement,
                                             @NotNull Processor<? super PsiReference> ignored) {
            return overflows.process(element,
                    () -> delegate.processTextOccurrence(element, offsetInElement, consumer));
        }
    }
}
