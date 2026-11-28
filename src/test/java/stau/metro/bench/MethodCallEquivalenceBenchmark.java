package stau.metro.bench;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.search.SearchRequestCollector;
import com.intellij.psi.search.SearchSession;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Stream;

/// Equivalence check for step 4 of docs/plans/2026-11-23-rendimiento.md (design in
/// docs/plans/2026-11-23-times-called-una-pasada.md): direct calls of every corpus method by (A) one ReferencesSearch
/// per method, today's algorithm and the oracle, (B) ReferencesSearch.searchOptimized batched by method name, (E1/E2)
/// the same batch with the word requests of SingleTargetRequestResultProcessor merged per word, without or with a
/// resolve prefilter, and (C) one walk resolving every reference. The first strategy is the reference; the test fails
/// if any other strategy gives a different call set for any method. Change STRATEGIES to compare others; C is known to
/// differ (constructors, non-physical copies).
public class MethodCallEquivalenceBenchmark extends LightJavaCodeInsightFixtureTestCase {

    private static final List<String> STRATEGIES = List.of("A", "E1", "P");

    private static final List<String> LIBRARIES = List.of("guava", "commons-math3", "commons-collections4");

    private static final LightProjectDescriptor LIBRARY_MODULES = new ProjectDescriptor(LanguageLevel.JDK_21) {
        @Override
        public void setUpProject(@NotNull Project project, @NotNull SetupHandler handler) throws Exception {
            super.setUpProject(project, handler);
            WriteAction.run(() -> {
                for (String library : LIBRARIES) {
                    final Module module = createModule(project, FileUtil.getTempDirectory() + "/" + library + ".iml");
                    createContentEntry(module, createSourceRoot(module, library + "_src"));
                }
            });
        }
    };

    private final List<VirtualFile> corpusFiles = new ArrayList<>();

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return LIBRARY_MODULES;
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            WriteAction.runAndWait(() -> {
                for (String library : LIBRARIES) {
                    final VirtualFile root = VirtualFileManager.getInstance().findFileByUrl("temp:///" + library + "_src");
                    for (VirtualFile child : root.getChildren()) {
                        child.delete(this);
                    }
                }
            });
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    public void testSameCallsAsReferencesSearch() throws Exception {
        final Path corpus = Path.of(System.getProperty("stau.benchmark.corpus"));
        for (String library : LIBRARIES) {
            final Path dir = corpus.resolve(library);
            final VirtualFile root = VirtualFileManager.getInstance().findFileByUrl("temp:///" + library + "_src");
            final List<Path> sources;
            try (Stream<Path> walk = Files.walk(dir)) {
                sources = walk.filter(path -> path.toString().endsWith(".java")).sorted().toList();
            }
            WriteAction.runAndWait(() -> {
                for (Path source : sources) {
                    corpusFiles.add(VfsTestUtil.createFile(root,
                            FileUtil.toSystemIndependentName(dir.relativize(source).toString()),
                            Files.readString(source, StandardCharsets.UTF_8)));
                }
            });
        }
        com.intellij.testFramework.IndexingTestUtil.waitUntilIndexesAreReady(getProject());
        final StringBuilder out = new StringBuilder();
        out.append("files ").append(corpusFiles.size()).append('\n');

        final List<String> chosen = STRATEGIES;
        final Map<String, Map<String, Set<String>>> results = new LinkedHashMap<>();
        int run = 0;
        for (String strategy : chosen) {
            final Supplier<Map<String, Set<String>>> work = switch (strategy) {
                case "A" -> this::perMethod;
                case "B" -> () -> batchedByName(0);
                case "E1" -> () -> batchedByName(1);
                case "E2" -> () -> batchedByName(2);
                case "C" -> this::walkAll;
                case "P" -> this::productionTotals;
                default -> throw new IllegalArgumentException(strategy);
            };
            results.put(strategy + "#" + (run++), timed(out, strategy, work));
            out.append("    getReferences ").append(getReferencesCalls.sumThenReset())
                    .append(", isReferenceTo ").append(isReferenceToCalls.sumThenReset())
                    .append(", processTextOccurrence ").append(occurrenceCalls.sumThenReset()).append('\n');
        }
        final Map<String, Set<String>> a = results.values().iterator().next();
        out.append("methods ").append(a.size()).append('\n');
        int differing = 0;
        for (Map.Entry<String, Map<String, Set<String>>> other : results.entrySet()) {
            if (!other.getKey().startsWith("P#")) {
                differing += compare(out, "first vs " + other.getKey(), a, other.getValue());
            }
        }
        // P gives the count of calls of MethodCallMap, ancestors included. The oracle keys a call by file path and
        // MethodCallMap by file identity, so a few methods (13 in the corpus, the same ones with the code before the
        // batching) count more in MethodCallMap, where non-physical copies of a file are different files with one
        // path. A call lost by the batching would show as a lower count, which fails here; the digests of the full
        // benchmark are the exact check.
        for (Map.Entry<String, Map<String, Set<String>>> other : results.entrySet()) {
            if (other.getKey().startsWith("P#")) {
                final Map<String, Set<String>> expected = totalsOfA(a);
                int fewer = 0;
                int more = 0;
                for (Map.Entry<String, Set<String>> entry : expected.entrySet()) {
                    final int want = Integer.parseInt(entry.getValue().iterator().next());
                    final int got = Integer.parseInt(other.getValue().get(entry.getKey()).iterator().next());
                    fewer += got < want ? 1 : 0;
                    more += got > want ? 1 : 0;
                }
                out.append("MethodCallMap vs A with ancestors: fewer calls in ").append(fewer).append(" methods, more in ")
                        .append(more).append('\n');
                differing += fewer;
            }
        }
        // name distribution
        final Map<String, Integer> perName = new HashMap<>();
        a.keySet().forEach(id -> perName.merge(id.substring(id.lastIndexOf('#') + 1), 1, Integer::sum));
        out.append("distinct names ").append(perName.size()).append('\n');
        perName.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(25)
                .forEach(n -> out.append("  ").append(n.getValue()).append(' ').append(n.getKey()).append('\n'));
        System.out.println(out);
        Files.createDirectories(Path.of("build", "benchmark"));
        Files.writeString(Path.of("build", "benchmark", "method-call-equivalence.txt"), out);
        assertEquals("methods whose call set differs from " + chosen.get(0) + " (see build/benchmark/method-call-equivalence.txt)",
                0, differing);
    }

    private static int compare(StringBuilder out, String label, Map<String, Set<String>> x, Map<String, Set<String>> y) {
        int differing = 0;
        final List<String> examples = new ArrayList<>();
        final Set<String> ids = new TreeSet<>(x.keySet());
        ids.addAll(y.keySet());
        for (String id : ids) {
            final Set<String> sx = x.getOrDefault(id, Set.of());
            final Set<String> sy = y.getOrDefault(id, Set.of());
            if (!sx.equals(sy)) {
                differing++;
                if (examples.size() < 15) {
                    final Set<String> onlyX = new TreeSet<>(sx);
                    onlyX.removeAll(sy);
                    final Set<String> onlyY = new TreeSet<>(sy);
                    onlyY.removeAll(sx);
                    examples.add("    " + id + " only-first=" + limit(onlyX) + " only-second=" + limit(onlyY)
                            + (x.containsKey(id) ? "" : " [absent in first]") + (y.containsKey(id) ? "" : " [absent in second]"));
                }
            }
        }
        out.append(label).append(": methods with different call sets = ").append(differing).append('\n');
        examples.forEach(e -> out.append(e).append('\n'));
        return differing;
    }

    private static String limit(Set<String> s) {
        return s.size() <= 3 ? s.toString() : s.stream().limit(3).toList() + "...(" + s.size() + ")";
    }

    private Map<String, Set<String>> timed(StringBuilder out, String label, Supplier<Map<String, Set<String>>> work) {
        WriteAction.run(() -> PsiManager.getInstance(getProject()).dropPsiCaches());
        System.gc();
        final CompletableFuture<Map<String, Set<String>>> future = new CompletableFuture<>();
        final long[] millis = new long[1];
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                ProgressManager.getInstance().runProcess(() -> {
                    final long start = System.nanoTime();
                    final Map<String, Set<String>> result = ReadAction.computeBlocking(work::get);
                    millis[0] = (System.nanoTime() - start) / 1_000_000;
                    future.complete(result);
                }, new EmptyProgressIndicator());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        final Map<String, Set<String>> result = PlatformTestUtil.waitForFuture(future, 3_600_000);
        out.append(String.format(Locale.ROOT, "%-32s %8d ms%n", label, millis[0]));
        System.out.println(label + " " + millis[0] + " ms");
        return result;
    }

    private List<PsiMethod> methods() {
        final PsiManager manager = PsiManager.getInstance(getProject());
        final List<PsiMethod> methods = new ArrayList<>();
        for (VirtualFile file : corpusFiles) {
            methods.addAll(PsiTreeUtil.findChildrenOfType(manager.findFile(file), PsiMethod.class));
        }
        return methods;
    }

    private static String idOf(PsiMethod method) {
        return method.getContainingFile().getVirtualFile().getPath() + "@" + method.getTextOffset() + "#" + method.getName();
    }

    // the filter of MethodCallMap.calculateCalls; the key as a string (file path and offset)
    private static String keyIfCall(PsiReference reference) {
        final PsiElement element = reference.getElement();
        if (PsiTreeUtil.getParentOfType(element, PsiDocCommentBase.class, PsiImportStatementBase.class) != null) {
            return null;
        }
        final PsiFile file = element.getContainingFile();
        if (!(file instanceof PsiClassOwner) && PsiTreeUtil.getParentOfType(element, PsiClass.class) == null) {
            return null;
        }
        final VirtualFile vFile = file.getOriginalFile().getVirtualFile();
        final int offset = element.getTextRange().getStartOffset() + reference.getRangeInElement().getStartOffset();
        return (vFile == null ? "?" : vFile.getPath()) + ":" + offset;
    }

    private Map<String, Set<String>> perMethod() {
        final GlobalSearchScope scope = GlobalSearchScope.projectScope(getProject());
        final Map<String, Set<String>> result = new HashMap<>();
        for (PsiMethod method : methods()) {
            final Set<String> calls = new HashSet<>();
            ReferencesSearch.search(method, scope).forEach(reference -> {
                ProgressManager.checkCanceled();
                final String key = keyIfCall(reference);
                if (key != null) {
                    calls.add(key);
                }
                return true;
            });
            result.put(idOf(method), calls);
        }
        return result;
    }

    // constructors: their name starts with an upper-case letter in this corpus
    private static Map<String, Set<String>> withoutConstructors(Map<String, Set<String>> calls) {
        final Map<String, Set<String>> result = new HashMap<>(calls);
        result.keySet().removeIf(id -> Character.isUpperCase(id.charAt(id.lastIndexOf('#') + 1)));
        return result;
    }

    private Map<String, Set<String>> batchedByName(int mode) {
        final GlobalSearchScope scope = GlobalSearchScope.projectScope(getProject());
        final PsiShortNamesCache names = PsiShortNamesCache.getInstance(getProject());
        final Map<String, Set<String>> direct = new HashMap<>();
        final Set<String> doneNames = new HashSet<>();
        int batches = 0;
        int fallbacks = 0;
        final Map<String, Set<String>> result = new HashMap<>();
        for (PsiMethod method : methods()) {
            if (!direct.containsKey(idOf(method)) && doneNames.add(method.getName())) {
                final Set<PsiMethod> targets = new LinkedHashSet<>(List.of(names.getMethodsByName(method.getName(), scope)));
                targets.add(method);
                if (mode > 0) {
                    searchIntercepted(targets, scope, direct, mode == 2);
                } else {
                    search(targets, scope, direct);
                }
                batches++;
            }
            if (!direct.containsKey(idOf(method))) {
                search(Set.of(method), scope, direct);
                fallbacks++;
            }
            result.put(idOf(method), direct.get(idOf(method)));
        }
        System.out.println("B/E batches " + batches + ", fallbacks " + fallbacks + ", merged " + mergedRequests
                + ", rest " + restRequests);
        mergedRequests = 0;
        restRequests = 0;
        return result;
    }

    private void search(Set<PsiMethod> targets, GlobalSearchScope scope, Map<String, Set<String>> direct) {
        final SearchRequestCollector collector = new SearchRequestCollector(new SearchSession(targets.toArray(PsiElement.EMPTY_ARRAY)));
        for (PsiMethod target : targets) {
            final Set<String> calls = java.util.concurrent.ConcurrentHashMap.newKeySet();
            direct.put(idOf(target), calls);
            ReferencesSearch.searchOptimized(target, scope, false, collector, reference -> {
                ProgressManager.checkCanceled();
                final String key = keyIfCall(reference);
                if (key != null) {
                    calls.add(key);
                }
                return true;
            });
        }
        PsiSearchHelper.getInstance(getProject()).processRequests(collector, reference -> true);
    }

    private record Entry(PsiMethod target, GlobalSearchScope scope, com.intellij.util.Processor<? super PsiReference> consumer) {
    }

    private record WordKey(String word, short context, boolean caseSensitive) {
    }

    /// The word requests of SingleTargetRequestResultProcessor(t) for several targets t and the same word, served by
    /// one pass: the references at each occurrence are taken once and tested against every target.
    private static final java.util.concurrent.atomic.LongAdder getReferencesCalls = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder isReferenceToCalls = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder occurrenceCalls = new java.util.concurrent.atomic.LongAdder();

    private static final class MultiTargetProcessor extends RequestResultProcessor {
        private final List<Entry> entries;
        private final boolean prefilter;
        private final Map<VirtualFile, List<Entry>> liveByFile = new java.util.concurrent.ConcurrentHashMap<>();

        MultiTargetProcessor(List<Entry> entries, boolean prefilter) {
            super(entries.toArray());
            this.entries = entries;
            this.prefilter = prefilter;
        }

        private List<Entry> live(VirtualFile file) {
            if (file == null) {
                return entries;
            }
            return liveByFile.computeIfAbsent(file, f -> entries.stream().filter(e -> e.scope().contains(f)).toList());
        }

        @Override
        public boolean processTextOccurrence(@NotNull PsiElement element, int offsetInElement,
                                             com.intellij.util.@NotNull Processor<? super PsiReference> ignored) {
            occurrenceCalls.increment();
            final List<Entry> live = live(com.intellij.psi.util.PsiUtilCore.getVirtualFile(element));
            if (live.isEmpty()) {
                return true;
            }
            getReferencesCalls.increment();
            final List<PsiReference> references = PsiReferenceService.getService()
                    .getReferences(element, new PsiReferenceService.Hints(null, offsetInElement));
            for (PsiReference reference : references) {
                ProgressManager.checkCanceled();
                if (!ReferenceRange.containsOffsetInElement(reference, offsetInElement)) {
                    continue;
                }
                Collection<Entry> candidates = live;
                if (prefilter) {
                    final List<PsiElement> resolved = new ArrayList<>(2);
                    if (reference instanceof PsiPolyVariantReference poly) {
                        for (ResolveResult result : poly.multiResolve(false)) {
                            resolved.add(result.getElement());
                        }
                    }
                    resolved.add(reference.resolve());
                    final PsiManager manager = element.getManager();
                    final List<Entry> matching = new ArrayList<>(1);
                    for (Entry entry : live) {
                        for (PsiElement target : resolved) {
                            if (target != null && manager.areElementsEquivalent(target, entry.target())) {
                                matching.add(entry);
                                break;
                            }
                        }
                    }
                    candidates = matching;
                }
                for (Entry entry : candidates) {
                    isReferenceToCalls.increment();
                    if (entry.target().isValid() && reference.isReferenceTo(entry.target())) {
                        entry.consumer().process(reference);
                    }
                }
            }
            return true;
        }
    }

    /// Routes the results of a request of the platform to the consumer of its target.
    private static final class RoutingProcessor extends RequestResultProcessor {
        private final RequestResultProcessor delegate;
        private final com.intellij.util.Processor<? super PsiReference> consumer;

        RoutingProcessor(RequestResultProcessor delegate, com.intellij.util.Processor<? super PsiReference> consumer) {
            super(delegate, consumer);
            this.delegate = delegate;
            this.consumer = consumer;
        }

        @Override
        public boolean processTextOccurrence(@NotNull PsiElement element, int offsetInElement,
                                             com.intellij.util.@NotNull Processor<? super PsiReference> ignored) {
            return delegate.processTextOccurrence(element, offsetInElement, consumer);
        }
    }

    // searchWord with a processor and no target is deprecated; its replacements take a target and derive a container
    // name from it, which would change the search this benchmark replays (a merged request has several targets)
    @SuppressWarnings("deprecation")
    private void searchIntercepted(Set<PsiMethod> targets, GlobalSearchScope scope, Map<String, Set<String>> direct, boolean prefilter) {
        final SearchSession session = new SearchSession(targets.toArray(PsiElement.EMPTY_ARRAY));
        final SearchRequestCollector rest = new SearchRequestCollector(session);
        final Map<WordKey, List<Entry>> merged = new LinkedHashMap<>();
        for (PsiMethod target : targets) {
            final Set<String> calls = java.util.concurrent.ConcurrentHashMap.newKeySet();
            direct.put(idOf(target), calls);
            final SearchRequestCollector top = new SearchRequestCollector(session);
            ReferencesSearch.searchOptimized(target, scope, false, top, reference -> {
                ProgressManager.checkCanceled();
                final String key = keyIfCall(reference);
                if (key != null) {
                    calls.add(key);
                }
                return true;
            });
            final RequestResultProcessor single = new SingleTargetRequestResultProcessor(target);
            for (QuerySearchRequest query : top.takeQueryRequests()) {
                query.runQuery();
                final com.intellij.util.Processor<? super PsiReference> consumer = query.processor;
                final SearchRequestCollector nested = query.collector;
                nested.takeQueryRequests().forEach(rest::searchQuery);
                nested.takeCustomSearchActions().forEach(action -> rest.searchCustom(p -> action.process(consumer)));
                for (PsiSearchRequest request : nested.takeSearchRequests()) {
                    if (request.searchScope instanceof GlobalSearchScope global && request.processor.equals(single)) {
                        merged.computeIfAbsent(new WordKey(request.word, request.searchContext, request.caseSensitive),
                                k -> new ArrayList<>()).add(new Entry(target, global, consumer));
                    } else {
                        rest.searchWord(request.word, request.searchScope, request.searchContext, request.caseSensitive,
                                new RoutingProcessor(request.processor, consumer));
                        restRequests++;
                    }
                }
            }
        }
        merged.forEach((key, entries) -> {
            final GlobalSearchScope union = GlobalSearchScope.union(entries.stream().map(Entry::scope).distinct().toList());
            rest.searchWord(key.word(), union, key.context(), key.caseSensitive(), new MultiTargetProcessor(entries, prefilter));
            mergedRequests++;
        });
        PsiSearchHelper.getInstance(getProject()).processRequests(rest, reference -> true);
    }

    private int restRequests;
    private int mergedRequests;

    /// The call counts of the production MethodCallMap (direct calls and those of the ancestors), one count per method.
    private Map<String, Set<String>> productionTotals() {
        final stau.metro.metrics.dependency.MethodCallMap map = new stau.metro.metrics.dependency.MethodCallMap();
        final Map<String, Set<String>> result = new HashMap<>();
        for (PsiMethod method : methods()) {
            result.put(idOf(method), Set.of(String.valueOf(map.countCalls(method))));
        }
        return result;
    }

    /// What the production map must count for each method: the union of the direct sets of A over the method and its
    /// ancestors in the project, as one count.
    private Map<String, Set<String>> totalsOfA(Map<String, Set<String>> direct) {
        final PsiManager manager = PsiManager.getInstance(getProject());
        final Map<String, Set<String>> result = new HashMap<>();
        for (PsiMethod method : methods()) {
            final Set<String> union = new HashSet<>();
            final Set<PsiMethod> visited = new HashSet<>();
            final Deque<PsiMethod> pending = new ArrayDeque<>(List.of(method));
            while (!pending.isEmpty()) {
                final PsiMethod current = pending.pop();
                if (visited.add(current)) {
                    union.addAll(direct.getOrDefault(idOf(current), Set.of()));
                    for (PsiMethod ancestor : current.findSuperMethods()) {
                        if (manager.isInProject(ancestor)) {
                            pending.push(ancestor);
                        }
                    }
                }
            }
            result.put(idOf(method), Set.of(String.valueOf(union.size())));
        }
        return result;
    }

    private Map<String, Set<String>> walkAll() {
        final PsiManager manager = PsiManager.getInstance(getProject());
        final Map<String, Set<String>> byTarget = new HashMap<>();
        for (VirtualFile vFile : corpusFiles) {
            final PsiFile file = manager.findFile(vFile);
            file.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    super.visitElement(element);
                    for (PsiReference reference : element.getReferences()) {
                        final List<PsiElement> targets = new ArrayList<>(1);
                        if (reference instanceof PsiPolyVariantReference poly) {
                            for (ResolveResult r : poly.multiResolve(false)) {
                                targets.add(r.getElement());
                            }
                        } else {
                            targets.add(reference.resolve());
                        }
                        for (PsiElement target : targets) {
                            if (target instanceof PsiMethod m && manager.isInProject(m)) {
                                final String key = keyIfCall(reference);
                                if (key != null) {
                                    byTarget.computeIfAbsent(idOf(m), x -> new HashSet<>()).add(key);
                                }
                            }
                        }
                    }
                }
            });
        }
        final Map<String, Set<String>> result = new HashMap<>();
        for (PsiMethod method : methods()) {
            result.put(idOf(method), byTarget.getOrDefault(idOf(method), Set.of()));
        }
        return result;
    }
}
