package stau.metro.metrics.dependency;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceService;
import com.intellij.psi.ReferenceRange;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.PsiSearchRequest;
import com.intellij.psi.search.QuerySearchRequest;
import com.intellij.psi.search.RequestResultProcessor;
import com.intellij.psi.search.SearchRequestCollector;
import com.intellij.psi.search.SearchSession;
import com.intellij.psi.search.SingleTargetRequestResultProcessor;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiUtilCore;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// The `ReferencesSearch` of several methods (the ones that share a name) in one go. Each method gets exactly the
/// references that `ReferencesSearch.search(method, scope)` would give it, but the standard word request of every
/// method (the platform's `SingleTargetRequestResultProcessor`) is merged into one request per word: each occurrence
/// of the name in the text is taken once for all the methods, instead of once per method. The requests of the other
/// searchers (constructors, accessors, Kotlin, annotation attributes, non-physical copies...) pass unchanged, routed to
/// the consumer of their method. Design: docs/plans/2026-11-23-times-called-una-pasada.md.
///
/// The consumers are called from several threads at once, so they must be thread-safe.
final class BatchedReferenceSearch {

    private record Entry(PsiMethod target, GlobalSearchScope scope, Processor<? super PsiReference> consumer) {
    }

    private record WordKey(String word, short context, boolean caseSensitive) {
    }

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

        consumers.forEach((target, consumer) -> {
            final SearchRequestCollector top = new SearchRequestCollector(session);
            ReferencesSearch.searchOptimized(target, scope, false, top, consumer);
            final RequestResultProcessor single = new SingleTargetRequestResultProcessor(target);
            for (QuerySearchRequest query : top.takeQueryRequests()) {
                query.runQuery();
                final Processor<? super PsiReference> queryConsumer = query.processor;
                final SearchRequestCollector nested = query.collector;
                nested.takeQueryRequests().forEach(rest::searchQuery);
                nested.takeCustomSearchActions().forEach(action -> rest.searchCustom(p -> action.process(queryConsumer)));
                for (PsiSearchRequest request : nested.takeSearchRequests()) {
                    if (request.searchScope instanceof GlobalSearchScope global && request.processor.equals(single)) {
                        merged.computeIfAbsent(new WordKey(request.word, request.searchContext, request.caseSensitive),
                                k -> new ArrayList<>()).add(new Entry(target, global, queryConsumer));
                    } else {
                        rest.searchWord(request.word, request.searchScope, request.searchContext, request.caseSensitive,
                                new RoutingProcessor(request.processor, queryConsumer));
                    }
                }
            }
        });
        merged.forEach((key, entries) -> {
            final GlobalSearchScope union = GlobalSearchScope.union(entries.stream().map(Entry::scope).distinct().toList());
            rest.searchWord(key.word(), union, key.context(), key.caseSensitive(), new MultiTargetProcessor(entries));
        });
        PsiSearchHelper.getInstance(first.getProject()).processRequests(rest, reference -> true);
    }

    /// The work of `SingleTargetRequestResultProcessor` for all the targets of a word at once: the references at an
    /// occurrence are taken once and each is tested against every target whose scope has the file.
    private static final class MultiTargetProcessor extends RequestResultProcessor {
        private final List<Entry> entries;
        private final Map<VirtualFile, List<Entry>> liveByFile = new ConcurrentHashMap<>();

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
            final List<Entry> live = live(PsiUtilCore.getVirtualFile(element));
            if (live.isEmpty()) {
                return true;
            }
            final List<PsiReference> references = PsiReferenceService.getService()
                    .getReferences(element, new PsiReferenceService.Hints(null, offsetInElement));
            for (PsiReference reference : references) {
                ProgressManager.checkCanceled();
                if (!ReferenceRange.containsOffsetInElement(reference, offsetInElement)) {
                    continue;
                }
                for (Entry entry : live) {
                    if (entry.target().isValid() && reference.isReferenceTo(entry.target())) {
                        entry.consumer().process(reference);
                    }
                }
            }
            return true;
        }
    }

    /// Hands the results of a request of the platform to the consumer of the method that asked for it.
    private static final class RoutingProcessor extends RequestResultProcessor {
        private final RequestResultProcessor delegate;
        private final Processor<? super PsiReference> consumer;

        RoutingProcessor(RequestResultProcessor delegate, Processor<? super PsiReference> consumer) {
            super(delegate, consumer);
            this.delegate = delegate;
            this.consumer = consumer;
        }

        @Override
        public boolean processTextOccurrence(@NotNull PsiElement element, int offsetInElement,
                                             @NotNull Processor<? super PsiReference> ignored) {
            return delegate.processTextOccurrence(element, offsetInElement, consumer);
        }
    }
}
