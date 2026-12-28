package stau.metro.metrics.kotlin;

import com.intellij.openapi.application.PathManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PsiTestUtil;
import kotlinx.coroutines.GlobalScope;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.testutil.MetricTestCase;

import java.io.File;
import java.util.List;
import java.util.Map;

/// The Kotlin coroutine risk metrics ([KotlinCoroutines]), by the definitions of the plan
/// (`docs/plans/2026-12-12-kotlin-coroutine-metrics.md`), with minimal stubs of `kotlinx.coroutines` declared under
/// the real package names, as the tests of Kotest and Spek do, and one test with the compiled library that the IDE
/// runs on. Every run is off the EDT ([KotlinFixtures#inBackground]), since the lambdas that end in `async` ask the
/// Analysis API.
public class KotlinCoroutinesTest extends MetricTestCase {

    private int files;

    private void addCoroutines() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        myFixture.addFileToProject("lib/kotlinx/coroutines/Coroutines.kt", """
                package kotlinx.coroutines
                interface Job { fun cancel() {}; suspend fun join() {} }
                interface Deferred<out T> : Job { suspend fun await(): T }
                interface CoroutineScope
                object GlobalScope : CoroutineScope
                fun CoroutineScope.launch(block: suspend CoroutineScope.() -> Unit): Job = TODO()
                fun <T> CoroutineScope.async(block: suspend CoroutineScope.() -> T): Deferred<T> = TODO()
                fun <T> runBlocking(block: suspend CoroutineScope.() -> T): T = TODO()
                suspend fun <T> awaitAll(vararg deferreds: Deferred<T>): List<T> = TODO()
                suspend fun <T> Collection<Deferred<T>>.awaitAll(): List<T> = TODO()
                """);
        myFixture.addFileToProject("lib/kotlinx/coroutines/channels/Channels.kt", """
                package kotlinx.coroutines.channels
                import kotlinx.coroutines.CoroutineScope
                interface ReceiveChannel<out E>
                interface ProducerScope<in E> : CoroutineScope
                fun <E> CoroutineScope.produce(block: suspend ProducerScope<E>.() -> Unit): ReceiveChannel<E> = TODO()
                """);
    }

    // the code goes in a file K.kt of package p, in a directory of its own for each call, after the imports of the
    // library
    private PsiFile kotlin(String code) {
        return myFixture.addFileToProject("d" + (++files) + "/p/K.kt", """
                package p
                import kotlinx.coroutines.*
                import kotlinx.coroutines.channels.produce
                """ + code + "\n");
    }

    private Map<String, Double> values(Metric metric, List<PsiFile> files) {
        return KotlinFixtures.inBackground(() -> calculate(metric, files));
    }

    private Map<String, Double> values(Metric metric, String code) {
        return values(metric, List.of(kotlin(code)));
    }

    // ---- GlobalScope ----

    private static final String GLOBAL_SCOPE = """
            class Own : CoroutineScope
            fun starts(own: Own) {
                GlobalScope.launch { }
                kotlinx.coroutines.GlobalScope.launch { }
                GlobalScope.produce<Int> { }
                own.launch { }
                with(GlobalScope) { launch { } }
            }
            suspend fun computes(): Int = GlobalScope.async { 1 }.await()""";

    public void testTheCallsOnGlobalScope() {
        addCoroutines();
        // the explicit receivers count; a scope of the project and an implicit receiver do not
        assertEquals(Map.of("p.KKt.starts(Own)", 3.0, "p.KKt.computes()", 1.0),
                values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, GLOBAL_SCOPE));
    }

    public void testAnImportAliasOfGlobalScopeCounts() {
        addCoroutines();
        // the alias hides the name GlobalScope in the file
        final PsiFile file = myFixture.addFileToProject("q/A.kt", """
                package q
                import kotlinx.coroutines.launch
                import kotlinx.coroutines.GlobalScope as Global
                fun f() { Global.launch { } }""");
        assertEquals(Map.of("q.AKt.f()", 1.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, List.of(file)));
    }

    public void testGlobalScopeInParenthesesCounts() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.f()", 2.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES,
                "fun f() { (GlobalScope).launch { }; (kotlinx.coroutines.GlobalScope).launch { } }"));
    }

    public void testAFunctionOfTheProjectNamedLaunchDoesNotCount() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.CoroutineScope.launch(() -> Unit)", 0.0, "p.KKt.f()", 0.0),
                values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, """
                        fun CoroutineScope.launch(block: () -> Unit) {}
                        fun f() { GlobalScope.launch { } }"""));
    }

    public void testWithoutTheLibraryEveryValueIsZero() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final String code = """
                fun f() {
                    GlobalScope.launch { }
                    runBlocking { }
                    GlobalScope.async { 1 }
                }""";
        final List<PsiFile> file = List.of(kotlin(code));
        assertEquals(Map.of("p.KKt.f()", 0.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, file));
        assertEquals(Map.of("p.KKt.f()", 0.0), values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, file));
        assertEquals(Map.of("p.KKt.f()", 0.0), values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, file));
        assertEquals(Map.of("p.KKt", 0.0), values(KotlinMetrics.CLASS_GLOBAL_SCOPE_USES, file));
        assertEquals(Map.of("p", 0.0), values(KotlinMetrics.PACKAGE_RUN_BLOCKING_CALLS, file));
        assertEquals(Map.of("project", 0.0), values(KotlinMetrics.PROJECT_ASYNC_WITHOUT_AWAIT, file));
    }

    public void testTheCompiledLibraryOfThePlatform() {
        // the jar of kotlinx.coroutines that the IDE itself runs on, whose declarations are compiled, not sources
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final File jar = new File(PathManager.getJarPathForClass(GlobalScope.class));
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "kotlinx-coroutines",
                jar.getParent(), jar.getName());
        final List<PsiFile> file = List.of(kotlin("""
                @OptIn(DelicateCoroutinesApi::class)
                fun f(scope: CoroutineScope) {
                    GlobalScope.launch { }
                    scope.async { 1 }
                    runBlocking { }
                }
                suspend fun g(scope: CoroutineScope) = scope.async { 1 }.await()
                suspend fun h(scope: CoroutineScope): Int {
                    val d = scope.async { 1 }
                    return d.await()
                }
                fun k(scope: CoroutineScope) {
                    val d = scope.async { 1 }
                    d.cancel()
                }"""));
        assertEquals(1.0, values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, file).get("p.KKt.f(CoroutineScope)"));
        assertEquals(1.0, values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, file).get("p.KKt.f(CoroutineScope)"));
        assertEquals(Map.of("p.KKt.f(CoroutineScope)", 1.0, "p.KKt.g(CoroutineScope)", 0.0,
                        "p.KKt.h(CoroutineScope)", 0.0, "p.KKt.k(CoroutineScope)", 1.0),
                values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, file));
    }

    // ---- runBlocking ----

    public void testRunBlockingOutsideATopLevelMainCounts() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.main()", 0.0, "p.KKt.work()", 1.0, "p.App.main(Array<String>)", 1.0,
                        "p.Starter.<init>()", 1.0),
                values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, """
                        fun main() {
                            runBlocking { }
                            fun local() = runBlocking { }
                            listOf(1).forEach { runBlocking { } }
                        }
                        fun work() = runBlocking { 1 }
                        object App { @JvmStatic fun main(args: Array<String>) { runBlocking { } } }
                        class Starter { val start = runBlocking { 0 } }"""));
    }

    public void testEveryTopLevelMainIsExempt() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.main(Array<String>)", 0.0, "p.KKt.main(Int)", 1.0),
                values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, """
                        suspend fun main(args: Array<String>) { runBlocking { } }
                        fun main(x: Int) { runBlocking { } }"""));
        assertEquals(Map.of("p.KKt.main(vararg String)", 0.0), values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS,
                "fun main(vararg args: String) { runBlocking { } }"));
    }

    public void testRunBlockingInATestDoesNotCount() {
        addCoroutines();
        underTestRoot(() -> {
            final PsiFile test = myFixture.addFileToProject("tests/p/WorkTest.kt", """
                    package p
                    import kotlinx.coroutines.runBlocking
                    class WorkTest { fun works() = runBlocking { 1 } }""");
            assertEquals(Map.of("p.WorkTest.works()", 0.0),
                    values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, List.of(test)));
            assertEquals(Map.of("p", 0.0), values(KotlinMetrics.PACKAGE_RUN_BLOCKING_CALLS, List.of(test)));
        });
    }

    public void testAFunctionOfTheProjectNamedRunBlockingDoesNotCount() {
        addCoroutines();
        final PsiFile file = myFixture.addFileToProject("q/R.kt", """
                package q
                fun <T> runBlocking(block: () -> T): T = block()
                fun f() = runBlocking { 1 }""");
        assertEquals(0.0, values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, List.of(file)).get("q.RKt.f()"));
    }

    // ---- async without await ----

    public void testAsyncWhoseDeferredIsAwaitedOrHandedOnDoesNotCount() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.awaited(CoroutineScope)", 0.0, "p.KKt.returned(CoroutineScope)", 0.0,
                        "p.KKt.consume(Deferred<Int>)", 0.0, "p.KKt.passed(CoroutineScope)", 0.0,
                        "p.KKt.mapped(CoroutineScope)", 0.0, "p.H.<init>(CoroutineScope)", 0.0,
                        "p.KKt.scoped(CoroutineScope, MutableList<Deferred<Int>>)", 0.0),
                values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, """
                        suspend fun awaited(scope: CoroutineScope): Int {
                            val a = scope.async { 1 }
                            val b = scope.async { 2 }
                            val c = scope.async { 3 }
                            var d: Deferred<Int>
                            d = scope.async { 4 }
                            val e = scope.async { 5 }
                            val all = awaitAll(b).size + listOf(c).awaitAll().size + e.let { it.await() }
                            return a.await() + scope.async { 6 }.await() + all + d.await()
                        }
                        fun returned(scope: CoroutineScope) = scope.async { 1 }
                        fun consume(d: Deferred<Int>) {}
                        fun passed(scope: CoroutineScope) {
                            consume(scope.async { 1 })
                            val kept = scope.async { 2 }
                            consume(kept)
                        }
                        fun mapped(scope: CoroutineScope) = listOf(1).map { scope.async { it } }
                        class H(scope: CoroutineScope) { val p = scope.async { 1 } }
                        fun scoped(scope: CoroutineScope, jobs: MutableList<Deferred<Int>>) {
                            val also = scope.async { 1 }
                            also.also { jobs.add(it) }
                            val let = scope.async { 2 }
                            let.let { jobs.add(it) }
                        }"""));
    }

    public void testAsyncWhoseDeferredIsDiscardedOrNeverAwaitedCounts() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.discarded(CoroutineScope)", 6.0, "p.KKt.kept(CoroutineScope)", 5.0,
                        "p.KKt.consume(Int)", 0.0, "p.KKt.files()", 0.0, "p.Holder.<init>()", 0.0),
                values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, """
                        fun discarded(scope: CoroutineScope) {
                            scope.async { 1 }
                            listOf(1).forEach { scope.async { it } }
                            scope.launch { async { 2 } }
                            for (i in 1..2) scope.async { i }
                            while (files() > 0) { scope.async { 3 } }
                            scope.async { 4 }
                        }
                        suspend fun kept(scope: CoroutineScope) {
                            val unused = scope.async { 1 }
                            val cancelled = scope.async { 2 }
                            cancelled.cancel()
                            val joined = scope.async { 6 }
                            joined.join()
                            val shadowed = scope.async { 3 }
                            listOf(4).forEach { shadowed -> consume(shadowed) }
                            val member = scope.async { 5 }
                            consume(Holder().member)
                        }
                        class Holder { val member = 0 }
                        fun consume(x: Int) {}
                        fun files() = 0"""));
    }

    public void testAsyncChainedWithACallThatDoesNotConsumeItsResultCounts() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.joined(CoroutineScope)", 1.0, "p.KKt.cancelled(CoroutineScope)", 1.0,
                        "p.KKt.inParentheses(CoroutineScope)", 1.0, "p.KKt.branches(CoroutineScope, Boolean)", 2.0,
                        "p.KKt.value(CoroutineScope)", 1.0, "p.KKt.nested(CoroutineScope)", 1.0,
                        "p.KKt.chained(CoroutineScope, MutableList<Deferred<Int>>)", 0.0,
                        "p.KKt.argument(CoroutineScope)", 0.0, "p.KKt.consume(Deferred<Int>)", 0.0),
                values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, """
                        suspend fun joined(scope: CoroutineScope) { scope.async { 1 }.join() }
                        fun cancelled(scope: CoroutineScope) = scope.async { 1 }.cancel()
                        suspend fun inParentheses(scope: CoroutineScope) { (scope.async { 1 }).join() }
                        suspend fun branches(scope: CoroutineScope, a: Boolean) {
                            (if (a) scope.async { 1 } else scope.async { 2 }).join()
                        }
                        fun value(scope: CoroutineScope) {
                            val nothing = scope.async { 1 }?.cancel()
                            consume(scope.async { 2 })
                        }
                        fun nested(scope: CoroutineScope) = scope.launch { async { 1 }.join() }
                        suspend fun chained(scope: CoroutineScope, jobs: MutableList<Deferred<Int>>): Int {
                            scope.async { 1 }.also { jobs.add(it) }
                            scope.async { 2 }.let { jobs.add(it) }
                            scope.async { 3 }.await()
                            return scope.async { 4 }.await()
                        }
                        fun argument(scope: CoroutineScope) = consume(scope.async { 1 })
                        fun consume(d: Deferred<Int>) {}"""));
    }

    // The value of each branch is that of its expression: discarded with it, or kept in a variable that nobody awaits
    public void testTheLastValueOfABranchIsThatOfItsExpression() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.branches(CoroutineScope, Boolean, Int)", 7.0,
                        "p.KKt.awaited(CoroutineScope, Boolean)", 0.0),
                values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, """
                        fun branches(scope: CoroutineScope, dirty: Boolean, n: Int) {
                            if (dirty) scope.async { 1 }
                            when (n) {
                                1 -> scope.async { 2 }
                                else -> {}
                            }
                            try { scope.async { 3 } } catch (e: Exception) { scope.async { 4 } }
                            try { } finally { scope.async { 5 } }
                            val x = if (dirty) scope.async { 6 } else null
                            val y = when (n) { 1 -> { scope.async { 7 } } else -> null }
                        }
                        suspend fun awaited(scope: CoroutineScope, dirty: Boolean): Any? {
                            val x = if (dirty) scope.async { 1 } else scope.async { 2 }
                            x.await()
                            return try { scope.async { 3 } } catch (e: Exception) { null }
                        }"""));
    }

    // What wraps an expression without changing its value does not take it: parentheses, an annotation, a label, a cast
    // and the two sides of an elvis, around the call or around the variable that holds it
    public void testWhatWrapsAnAsyncDoesNotTakeItsValue() {
        addCoroutines();
        assertEquals(Map.of("p.KKt.discarded(CoroutineScope, CoroutineScope?)", 6.0,
                        "p.KKt.kept(CoroutineScope, CoroutineScope?)", 4.0,
                        "p.KKt.awaited(CoroutineScope, CoroutineScope?)", 0.0),
                values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, """
                        fun discarded(scope: CoroutineScope, other: CoroutineScope?) {
                            @Suppress("DeferredResultUnused") scope.async { 1 }
                            label@ scope.async { 2 }
                            scope.async { 3 } as Job
                            other?.async { 4 } ?: scope.async { 5 }
                            (scope.async { 6 } as Job).cancel()
                        }
                        suspend fun kept(scope: CoroutineScope, other: CoroutineScope?) {
                            val a = scope.async { 1 } as Job
                            val b = other?.async { 2 } ?: scope.async { 3 }
                            (b as Job).join()
                            val c = @Suppress("unused") scope.async { 4 }
                            (c).cancel()
                        }
                        suspend fun awaited(scope: CoroutineScope, other: CoroutineScope?): Any {
                            val a = other?.async { 1 } ?: return scope.async { 2 } as Job
                            return (a).await()
                        }"""));
    }

    public void testTheAliasesOfImportedFunctionsAreFollowed() {
        addCoroutines();
        final List<PsiFile> file = List.of(myFixture.addFileToProject("q/A.kt", """
                package q
                import kotlinx.coroutines.CoroutineScope
                import kotlinx.coroutines.GlobalScope
                import kotlinx.coroutines.async as go
                import kotlinx.coroutines.launch as start
                import kotlinx.coroutines.runBlocking as block
                fun f(scope: CoroutineScope) {
                    GlobalScope.start { }
                    scope.go { 1 }
                    block { }
                }"""));
        assertEquals(Map.of("q.AKt.f(CoroutineScope)", 1.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, file));
        assertEquals(Map.of("q.AKt.f(CoroutineScope)", 1.0), values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, file));
        assertEquals(Map.of("q.AKt.f(CoroutineScope)", 1.0), values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, file));
    }

    public void testAnAliasThatReusesTheNameOfAnotherCandidateCountsAsTheFunctionItResolvesTo() {
        addCoroutines();
        // async under the name launch: the call on GlobalScope is an async whose Deferred is discarded
        final List<PsiFile> asLaunch = List.of(myFixture.addFileToProject("q/L.kt", """
                package q
                import kotlinx.coroutines.GlobalScope
                import kotlinx.coroutines.async as launch
                fun f() { GlobalScope.launch { } }"""));
        assertEquals(Map.of("q.LKt.f()", 1.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, asLaunch));
        assertEquals(Map.of("q.LKt.f()", 1.0), values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, asLaunch));
        // launch under the name async: it is a GlobalScope use, and not an async
        final List<PsiFile> asAsync = List.of(myFixture.addFileToProject("q/A.kt", """
                package q
                import kotlinx.coroutines.GlobalScope
                import kotlinx.coroutines.launch as async
                fun f() { GlobalScope.async { } }"""));
        assertEquals(Map.of("q.AKt.f()", 1.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, asAsync));
        assertEquals(Map.of("q.AKt.f()", 0.0), values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, asAsync));
    }

    public void testAnAliasThatCrossesRunBlockingIsFollowed() {
        addCoroutines();
        // runBlocking under the name launch, launch under the name runBlocking
        final List<PsiFile> file = List.of(myFixture.addFileToProject("q/R.kt", """
                package q
                import kotlinx.coroutines.GlobalScope
                import kotlinx.coroutines.runBlocking as launch
                import kotlinx.coroutines.launch as runBlocking
                fun f() = launch { 1 }
                fun g() { GlobalScope.runBlocking { } }"""));
        assertEquals(Map.of("q.RKt.f()", 1.0, "q.RKt.g()", 0.0),
                values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, file));
        assertEquals(Map.of("q.RKt.f()", 0.0, "q.RKt.g()", 1.0),
                values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, file));
    }

    public void testAnAliasWinsOverAProjectFunctionOfTheSameName() {
        addCoroutines();
        // the explicit import wins over the declarations of the package, so GlobalScope.launch is the async of the
        // library, not the launch of the file, which nothing calls
        final List<PsiFile> file = List.of(myFixture.addFileToProject("q/P.kt", """
                package q
                import kotlinx.coroutines.CoroutineScope
                import kotlinx.coroutines.GlobalScope
                import kotlinx.coroutines.async as launch
                fun CoroutineScope.launch(block: () -> Unit) {}
                fun f() { GlobalScope.launch { } }"""));
        assertEquals(Map.of("q.PKt.CoroutineScope.launch(() -> Unit)", 0.0, "q.PKt.f()", 1.0),
                values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, file));
        assertEquals(Map.of("q.PKt.CoroutineScope.launch(() -> Unit)", 0.0, "q.PKt.f()", 1.0),
                values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, file));
    }

    public void testACrossedAliasOfRunBlockingInAMainIsRuledOutBeforeItIsResolved() {
        addCoroutines();
        // a main is exempt from runBlocking, but the name runBlocking can still be the launch of the library
        final List<PsiFile> launch = List.of(myFixture.addFileToProject("q/M.kt", """
                package q
                import kotlinx.coroutines.GlobalScope
                import kotlinx.coroutines.launch as runBlocking
                fun main() { GlobalScope.runBlocking { } }"""));
        assertEquals(Map.of("q.MKt.main()", 1.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, launch));
        assertEquals(Map.of("q.MKt.main()", 0.0), values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, launch));
        // and the name launch can be the runBlocking of the library, which a main exempts
        final List<PsiFile> runBlocking = List.of(myFixture.addFileToProject("q/N.kt", """
                package q
                import kotlinx.coroutines.runBlocking as launch
                fun main() { launch { } }"""));
        assertEquals(Map.of("q.NKt.main()", 0.0), values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, runBlocking));
        assertEquals(Map.of("q.NKt.main()", 0.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, runBlocking));
    }

    public void testACrossedAliasOfRunBlockingInATestIsRuledOutBeforeItIsResolved() {
        addCoroutines();
        underTestRoot(() -> {
            final List<PsiFile> launch = List.of(myFixture.addFileToProject("tests/q/ATest.kt", """
                    package q
                    import kotlinx.coroutines.GlobalScope
                    import kotlinx.coroutines.launch as runBlocking
                    class ATest { fun a() { GlobalScope.runBlocking { } } }"""));
            assertEquals(Map.of("q.ATest.a()", 1.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, launch));
            assertEquals(Map.of("q.ATest.a()", 0.0), values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, launch));
            final List<PsiFile> runBlocking = List.of(myFixture.addFileToProject("tests/q/BTest.kt", """
                    package q
                    import kotlinx.coroutines.runBlocking as launch
                    class BTest { fun b() { launch { } } }"""));
            assertEquals(Map.of("q.BTest.b()", 0.0), values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, runBlocking));
            assertEquals(Map.of("q.BTest.b()", 0.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, runBlocking));
        });
    }

    public void testProduceUnderTheNameOfAnotherCandidateIsFollowed() {
        addCoroutines();
        // produce lives in kotlinx.coroutines.channels; under the name launch it is no launch and no async
        final List<PsiFile> file = List.of(myFixture.addFileToProject("q/C.kt", """
                package q
                import kotlinx.coroutines.GlobalScope
                import kotlinx.coroutines.channels.produce as launch
                fun f() { GlobalScope.launch<Int> { } }"""));
        assertEquals(Map.of("q.CKt.f()", 1.0), values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, file));
        assertEquals(Map.of("q.CKt.f()", 0.0), values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, file));
    }

    // The compiler itself can overflow the stack on a deep expression of a function where anything is resolved
    // (KotlinCohesionTest), so the deep expression has no candidate and the walks go through it, while the 2000
    // references to the variable are the arguments of one call, each looked up in the tree
    public void testAHugeExpressionAndThousandsOfReferencesDoNotOverflowTheStack() {
        addCoroutines();
        final String states = "d.isActive" + ", d.isActive".repeat(1_999);
        final List<PsiFile> file = List.of(kotlin("fun huge(a: Boolean) = a" + " || a".repeat(1_999) + "\n"
                + "fun count(vararg states: Boolean) = states.size\n"
                + "fun never(scope: CoroutineScope): Int {\n"
                + "    val d = scope.async { 1 }\n    return count(" + states + ")\n}\n"
                + "suspend fun last(scope: CoroutineScope): Int {\n"
                + "    val d = scope.async { 1 }\n    return count(" + states + ") + d.await()\n}"));
        // the first never awaits d, the second does after its 2000 states
        assertEquals(Map.of("p.KKt.huge(Boolean)", 0.0, "p.KKt.count(vararg Boolean)", 0.0,
                        "p.KKt.never(CoroutineScope)", 1.0, "p.KKt.last(CoroutineScope)", 0.0),
                values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, file));
    }

    public void testAProjectFunctionNamedAsyncDoesNotCount() {
        addCoroutines();
        final PsiFile file = myFixture.addFileToProject("q/A.kt", """
                package q
                fun <T> async(block: () -> T): T = block()
                fun f() { async { 1 } }""");
        assertEquals(0.0, values(KotlinMetrics.METHOD_ASYNC_WITHOUT_AWAIT, List.of(file)).get("q.AKt.f()"));
    }

    // ---- the levels ----

    private static final String LEVELS = """
            class C {
                val job = GlobalScope.launch { }
                fun m() { GlobalScope.launch { } }
                val o = object { fun x() { GlobalScope.launch { } } }
                class N { fun n() { GlobalScope.launch { } } }
                companion object { fun c() { GlobalScope.launch { } } }
            }
            interface I { fun i() { GlobalScope.launch { } } }
            val top = GlobalScope.launch { }
            fun f() { GlobalScope.launch { } }""";

    public void testEachLevelCountsTheCallsOfItsCode() {
        addCoroutines();
        final List<PsiFile> file = List.of(kotlin(LEVELS));
        final Map<String, Double> methods = values(KotlinMetrics.METHOD_GLOBAL_SCOPE_USES, file);
        // the member of the object expression has a row of its own, which the <init> row leaves out
        assertEquals(1.0, methods.get("p.C.<init>()"));
        assertEquals(1.0, methods.get("p.C.m()"));
        assertEquals(1.0, methods.get("p.C$1.x()"));
        assertEquals(1.0, methods.get("p.KKt.f()"));
        // the class leaves out its nested classes with a row, the interface has no value, the file class has the
        // top-level code
        assertEquals(Map.of("p.C", 3.0, "p.C.N", 1.0, "p.C.Companion", 1.0, "p.KKt", 2.0),
                values(KotlinMetrics.CLASS_GLOBAL_SCOPE_USES, file));
        // the package, the module and the project count every call of the file
        assertEquals(Map.of("p", 8.0), values(KotlinMetrics.PACKAGE_GLOBAL_SCOPE_USES, file));
        assertEquals(Map.of(getModule().getName(), 8.0), values(KotlinMetrics.MODULE_GLOBAL_SCOPE_USES, file));
        assertEquals(Map.of("project", 8.0), values(KotlinMetrics.PROJECT_GLOBAL_SCOPE_USES, file));
    }

    public void testTheLevelsOfRunBlockingAndAsync() {
        addCoroutines();
        final List<PsiFile> file = List.of(kotlin("""
                class W(val scope: CoroutineScope) {
                    fun w() = runBlocking { 1 }
                    fun v() { scope.async { 1 } }
                }
                fun main() { runBlocking { } }"""));
        assertEquals(Map.of("p.W", 1.0, "p.KKt", 0.0), values(KotlinMetrics.CLASS_RUN_BLOCKING_CALLS, file));
        assertEquals(Map.of("p.W", 1.0, "p.KKt", 0.0), values(KotlinMetrics.CLASS_ASYNC_WITHOUT_AWAIT, file));
        assertEquals(Map.of("p", 1.0), values(KotlinMetrics.PACKAGE_RUN_BLOCKING_CALLS, file));
        assertEquals(Map.of(getModule().getName(), 1.0), values(KotlinMetrics.MODULE_ASYNC_WITHOUT_AWAIT, file));
    }

    public void testAnAbstractFunctionHasNoValue() {
        addCoroutines();
        assertEquals(Map.of("p.A.b()", 0.0),
                values(KotlinMetrics.METHOD_RUN_BLOCKING_CALLS, "abstract class A { abstract fun a(); fun b() {} }"));
    }

    // ---- Java and the profile ----

    public void testJavaCodeHasNoValue() {
        final List<PsiFile> java = List.of(myFixture.addFileToProject("p/J.java", "package p; class J { void m() {} }"));
        for (final Metric metric : KotlinMetrics.COROUTINE_RISKS) {
            final Map<String, Double> expected = metric.getLevel() == MetricLevel.PROJECT
                    ? Map.of("project", 0.0) : Map.of();
            assertEquals(metric.getId(), expected, values(metric, java));
        }
    }

    public void testTheRisksAreInTheKotlinIdiomsProfile() {
        final PrebuiltMetricProfile idioms = new KotlinMetricProvider().getPrebuiltProfiles().stream()
                .filter(profile -> profile.getId().equals("kotlin-idioms"))
                .findFirst()
                .orElseThrow();
        for (final Metric metric : KotlinMetrics.COROUTINE_RISKS) {
            assertTrue(metric.getId(), idioms.getMetricIds().contains(metric.getId()));
        }
    }
}
