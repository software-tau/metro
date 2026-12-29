import org.jetbrains.changelog.Changelog
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.models.ProductRelease
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask
import java.time.Duration
import java.time.Instant

plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
    id("org.jetbrains.changelog") version "2.5.0"
}

// One plugin for IntelliJ IDEA 2026.2.1 and later, and the other IDEs with Java support: the charts are optional
// content modules (src/main/resources/stau.metro.charts.*.xml), one for each place the charts module of the IDE has
// been.
// ./gradlew ... -PplatformLine=263 builds and tests the same plugin against IntelliJ IDEA 2026.3; the artifact to
// publish is the default one, built against 2026.2, the lowest line it supports
val platformLine = providers.gradleProperty("platformLine").getOrElse("262")
require(platformLine == "262" || platformLine == "263") { "platformLine must be 262 or 263, not $platformLine" }

// -PverifyNextEap=true makes verifyPlugin check only the latest early access build of IntelliJ IDEA, for the scheduled
// workflow; the default is the fixed list of released IDEs
val verifyNextEap = providers.gradleProperty("verifyNextEap").map(String::toBoolean).getOrElse(false)

group = "stau.metro"
val baseVersion = "0.2.1"
version = baseVersion

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// stau/metro/plugin-version.properties: the version written into snapshots (stau.metro.run.MetricsRun),
// without platform API
val pluginVersionResources = tasks.register("pluginVersionResources") {
    val outputDir = layout.buildDirectory.dir("generated/pluginVersion")
    val pluginVersion = version.toString()
    inputs.property("version", pluginVersion)
    outputs.dir(outputDir)
    doLast {
        val file = outputDir.get().file("stau/metro/plugin-version.properties").asFile
        file.parentFile.mkdirs()
        file.writeText("version=$pluginVersion\n")
    }
}

sourceSets {
    main {
        resources.srcDir(pluginVersionResources)
    }
}

// META-INF/LICENSE and META-INF/NOTICE: in the plugin jar and on the test classpath
tasks.processResources {
    from(files("LICENSE", "NOTICE")) {
        into("META-INF")
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

// The MCP server takes the names of the arguments of a tool from those of the parameters of its method (stau.metro.mcp),
// which are only in the class files with this option
tasks.compileJava {
    options.compilerArgs.add("-parameters")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.opentest4j:opentest4j:1.3.0")

    intellijPlatform {
        intellijIdea(if (platformLine == "262") "2026.2.3" else "2026.3")
        testFramework(TestFrameworkType.Platform)
        testFramework(TestFrameworkType.Plugin.Java)

        bundledPlugin("com.intellij.java")
        bundledPlugin("org.jetbrains.kotlin")
        bundledPlugin("Git4Idea")
        // Lombok, only for the tests: the metrics of the members that it generates
        testBundledPlugin("Lombook Plugin")
        // The MCP server, to compile and test the tools that the plugin adds to it (stau.metro.mcp.xml)
        bundledPlugin("com.intellij.mcpServer")
        // The charts module, to compile and test the charts: a platform module in 2026.2, a plugin from 2026.3 on
        if (platformLine == "262") {
            bundledModule("intellij.charts")
        } else {
            bundledPlugin("com.intellij.platform.charts")
        }
    }
}

changelog {
    repositoryUrl = "https://github.com/software-tau/metro"
    // The release tags are release/X.Y.Z, so the comparison links use that prefix
    versionPrefix = "release/"
    groups = listOf("Added", "Changed", "Fixed")
    // patchChangelog names the released section after the plugin version, the same for every platform line
    version = baseVersion
}

intellijPlatform {
    pluginConfiguration {
        // The notes of the base version's section of CHANGELOG.md once patchChangelog has written it, the Unreleased
        // ones before that
        changeNotes = provider {
            changelog.renderItem(
                (changelog.getOrNull(baseVersion) ?: changelog.getUnreleased())
                    .withHeader(false).withEmptySections(false),
                Changelog.OutputType.HTML,
            )
        }
        ideaVersion {
            // IntelliJ IDEA 2026.2.1: the Kotlin plugin of 2026.2 and 2026.2.0.1 (262.8665) lacks part of the Analysis
            // API that the Kotlin measures call (analyze in org.jetbrains.kotlin.analysis.api.session, kaModule), so
            // measuring a Kotlin file failed there. verifyPlugin checks this build too
            sinceBuild = "262.9437"
            untilBuild = provider { null }
        }
    }

    // Secrets come from the environment, never from the repository: CERTIFICATE_CHAIN and PRIVATE_KEY (PEM),
    // PRIVATE_KEY_PASSWORD, and PUBLISH_TOKEN (a JetBrains Marketplace token)
    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }

    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }

    pluginVerification {
        // Experimental usages (PsiDeconstructionPattern) are deliberate. Deprecated usages are reported without failing
        // the build, to be replaced before their removal: SearchRequestCollector.searchWord (BatchedReferenceSearch)
        failureLevel = listOf(
            VerifyPluginTask.FailureLevel.COMPATIBILITY_PROBLEMS,
            VerifyPluginTask.FailureLevel.SCHEDULED_FOR_REMOVAL_API_USAGES,
            VerifyPluginTask.FailureLevel.INTERNAL_API_USAGES,
            VerifyPluginTask.FailureLevel.OVERRIDE_ONLY_API_USAGES,
            VerifyPluginTask.FailureLevel.MISSING_DEPENDENCIES,
            VerifyPluginTask.FailureLevel.INVALID_PLUGIN,
            VerifyPluginTask.FailureLevel.NON_EXTENDABLE_API_USAGES,
            VerifyPluginTask.FailureLevel.NOT_DYNAMIC,
        )
        ides {
            if (verifyNextEap) {
                // The scheduled check (see the README): only the latest early access or release candidate build of
                // IntelliJ IDEA, which is the one the Marketplace would offer the plugin to next
                latest {
                    types = listOf(IntelliJPlatformType.IntellijIdea)
                    channels = listOf(ProductRelease.Channel.EAP, ProductRelease.Channel.RC)
                }
            } else {
                // The first IntelliJ IDEA that sinceBuild admits, 2026.2.1
                create(IntelliJPlatformType.IntellijIdea, "2026.2.1")
                // The latest IntelliJ IDEA of each line from 2026.2 on
                recommended()
                // The latest Android Studio of each line from 2026.2 on, which has no charts module: the plugin must
                // load there without its charts
                select {
                    types = listOf(IntelliJPlatformType.AndroidStudio)
                    channels = listOf(ProductRelease.Channel.RELEASE, ProductRelease.Channel.PATCH)
                }
            }
        }
    }
}

val regenerateMetricReference =
    providers.gradleProperty("regenerateMetricReference").map(String::toBoolean).getOrElse(false)
val regenerateGolden = providers.gradleProperty("regenerateGolden").map(String::toBoolean).getOrElse(false)

tasks.test {
    // Classes run sequentially within a test JVM, which the Locale.setDefault tests rely on; one JVM because the
    // platform test sandbox is shared
    maxParallelForks = 1
    // Relative to the project directory (the working directory below), so the task's cache key does not depend on
    // where the project is checked out
    workingDir = layout.projectDirectory.asFile
    systemProperty("stau.plugin.version", version.toString())
    // Read by the tests that keep what the plugin says and writes in step with them (CiJobTest, ValueChangesTest)
    inputs.files("README.md", "CHANGELOG.md", "docs/issues-export.md").withPropertyName("documents")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // -PregenerateMetricReference=true rewrites src/test/resources/metric-metadata-reference.txt instead of comparing
    systemProperty("stau.metrics.reference.source", "src/test/resources/metric-metadata-reference.txt")
    systemProperty("stau.metrics.reference.regenerate", regenerateMetricReference.toString())
    if (regenerateMetricReference) {
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
    // -PregenerateGolden=true rewrites the files of src/test/resources/golden instead of comparing them
    systemProperty("stau.golden.source", "src/test/resources/golden")
    systemProperty("stau.golden.regenerate", regenerateGolden.toString())
    if (regenerateGolden) {
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
}

// ./gradlew test -Pbenchmark=true runs only stau.metro.bench.MetricsRunBenchmark, which times the full and the quick
// profile over a fixed corpus: the sources of three open source libraries pinned by version (1,964 Java files), one
// module each. The plain test task leaves the benchmark out. -PbenchmarkJfr=<file> also records a JFR session.
// The other classes of stau.metro.bench run only when named with --tests, e.g.
// ./gradlew test -Pbenchmark=true --tests stau.metro.bench.ProfileRunBenchmark (or KotlinMetricsBenchmark, for Kotlin)
val benchmark = providers.gradleProperty("benchmark").map(String::toBoolean).getOrElse(false)
// a build script filter and --tests must both match, so the default narrows to MetricsRunBenchmark only without --tests
val testsOnCommandLine = gradle.startParameter.taskRequests.any { request ->
    request.args.any { it == "--tests" || it.startsWith("--tests=") }
}
val benchmarkJfr = providers.gradleProperty("benchmarkJfr")
val benchmarkCorpus = configurations.create("benchmarkCorpus") {
    isTransitive = false
}
dependencies {
    benchmarkCorpus("com.google.guava:guava:33.4.8-jre:sources")
    benchmarkCorpus("org.apache.commons:commons-math3:3.6.1:sources")
    benchmarkCorpus("org.apache.commons:commons-collections4:4.5.0:sources")
}
val unpackBenchmarkCorpus = tasks.register<Sync>("unpackBenchmarkCorpus") {
    // one directory per library, named after the artifact
    // the artifacts are resolved lazily, at execution time: configuring the build downloads nothing
    listOf("guava", "commons-math3", "commons-collections4").forEach { name ->
        from(zipTree(provider { benchmarkCorpus.files.single { it.name.startsWith("$name-") } })) {
            include("**/*.java")
            into(name)
        }
    }
    into(layout.buildDirectory.dir("benchmark-corpus"))
}

tasks.test {
    if (benchmark) {
        dependsOn(unpackBenchmarkCorpus)
        filter.includeTestsMatching(
            if (testsOnCommandLine) "stau.metro.bench.*" else "stau.metro.bench.MetricsRunBenchmark"
        )
        systemProperty("stau.benchmark.corpus", layout.buildDirectory.dir("benchmark-corpus").get().asFile.path)
        // a measurement, never up to date and never taken from the cache
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
        // deep stacks for any recording, the -PbenchmarkJfr one or one a benchmark starts itself (ProfileRunBenchmark)
        jvmArgs("-XX:FlightRecorderOptions:stackdepth=512")
        if (benchmarkJfr.isPresent) {
            jvmArgs("-XX:StartFlightRecording=filename=${file(benchmarkJfr.get()).absolutePath},settings=profile")
        }
    } else {
        exclude("stau/metro/bench/**")
    }
}

// ./gradlew runIdeScreenshots takes the screenshots of the user help (tools/screenshots/README.md): a sandbox IDE of its
// own, with the screenshots plugin next to Stau Metro, opens the sources of Commons Collections 4.5.0 (the benchmark
// corpus), takes every shot into build/screenshots and closes. -PscreenshotsOnly=a,b takes only some, and
// -PscreenshotsLanguage=es takes them with the plugin in Spanish, into build/screenshots/es. The screenshots plugin is
// its own source set and jar: it never goes into the plugin ZIP.
val screenshots: SourceSet = sourceSets.create("screenshots") {
    java.srcDir("tools/screenshots/src/main/java")
    // No resources: the IntelliJ Platform plugin puts the patched plugin.xml of Stau Metro in every processed
    // resources directory, so the jar takes the descriptor of the screenshots plugin from its sources
    resources.setSrcDirs(emptyList<Any>())
    // The classpath the plugin compiles against, the IDE included, and the plugin itself
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
}
val screenshotsJar = tasks.register<Jar>("screenshotsJar") {
    archiveBaseName = "stau-metro-screenshots"
    destinationDirectory = layout.buildDirectory.dir("screenshots/plugin")
    from(screenshots.output.classesDirs)
    from("tools/screenshots/src/main/resources")
}
// The project the shots are taken on, laid out again on every run, so a shot that changes its code (the comparison)
// starts from the same sources. It is a Git repository, for the Summary to show the commits that changed the files of
// the hot spots and their priority. Its history is made up, not that of Commons Collections: a first commit too old to
// be counted and then, up to today, as many commits as said below for each file. A commit takes one of the empty lines
// that the first one has at the end of the file, so the last one leaves the sources as they are in the library.
val screenshotsProjectDir = layout.buildDirectory.dir("screenshots/commons-collections4")
val screenshotsProject = tasks.register<Sync>("screenshotsProject") {
    dependsOn(unpackBenchmarkCorpus)
    from(layout.buildDirectory.dir("benchmark-corpus/commons-collections4")) {
        into("src/main/java")
    }
    from("tools/screenshots/project/idea") {
        into(".idea")
    }
    from("tools/screenshots/project/module.xml") {
        rename { "commons-collections4.iml" }
    }
    into(screenshotsProjectDir)

    // The dates of the commits are relative to today
    outputs.upToDateWhen { false }
    // Locals, so that the action does not capture the build script (configuration cache)
    val dir = screenshotsProjectDir.get().asFile
    val noConfig = temporaryDir.resolve("empty.gitconfig")
    val commitsByFile = mapOf(
        "CollectionUtils" to 14,
        "IteratorUtils" to 3,
        "ListUtils" to 6,
        "MapUtils" to 8,
        "PredicateUtils" to 1,
        "bidimap/TreeBidiMap" to 5,
        "list/TreeList" to 7,
        "map/AbstractHashedMap" to 4,
        "map/Flat3Map" to 2,
        "trie/AbstractPatriciaTrie" to 9,
    )
    doLast {
        noConfig.writeText("")
        fun git(daysAgo: Long, vararg arguments: String) {
            // Without its maintenance, which packs in the background while the next commits are made: one was lost, and
            // the Summary had no commits to count
            val builder = ProcessBuilder(
                listOf("git", "-c", "user.name=Test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false",
                    "-c", "core.autocrlf=false", "-c", "maintenance.auto=false", "-c", "gc.auto=0") + arguments
            ).directory(dir).inheritIO()
            val date = "${Instant.now().minus(Duration.ofDays(daysAgo)).epochSecond} +0000"
            builder.environment().putAll(mapOf(
                "GIT_CONFIG_NOSYSTEM" to "1", "GIT_CONFIG_GLOBAL" to noConfig.absolutePath,
                "GIT_AUTHOR_DATE" to date, "GIT_COMMITTER_DATE" to date,
            ))
            val process = try {
                builder.start()
            } catch (e: java.io.IOException) {
                throw GradleException("runIdeScreenshots needs the git command on the PATH", e)
            }
            check(process.waitFor() == 0) { "git ${arguments.toList()} failed in $dir" }
        }
        // Sync leaves the repository of the run before, which Gradle excludes by default
        val repository = dir.resolve(".git")
        check(repository.deleteRecursively()) { "Cannot delete $repository" }
        val sources = commitsByFile.mapKeys { (name, _) ->
            dir.resolve("src/main/java/org/apache/commons/collections4/$name.java")
        }
        val texts = sources.keys.associateWith { it.readBytes() }
        fun write(file: File, emptyLines: Int) =
            file.writeBytes(texts.getValue(file) + ByteArray(emptyLines) { '\n'.code.toByte() })
        sources.forEach { (file, commits) -> write(file, commits) }
        // init -b main would need Git 2.28
        git(0, "init", "-q")
        git(0, "symbolic-ref", "HEAD", "refs/heads/main")
        // The IDE asks who commits before it runs the check that a shot is of
        git(0, "config", "user.name", "Test")
        git(0, "config", "user.email", "test@example.com")
        // What the IDE writes is not of the repository, so it does not offer to add it
        repository.resolve("info").mkdirs()
        repository.resolve("info/exclude").writeText("/.idea/\n/*.iml\n")
        git(1000, "add", "src")
        git(1000, "commit", "-q", "-m", "Commons Collections 4.5.0")
        val last = commitsByFile.values.max()
        for (commit in 1..last) {
            sources.filterValues { it >= commit }.forEach { (file, commits) -> write(file, commits - commit) }
            // One every 20 days: the first is within the 12 months that the Summary counts by default
            val daysAgo = 20L * (last - commit) + 1
            git(daysAgo, "commit", "-q", "-a", "-m", "Change $commit")
        }
    }
}
val screenshotsOnly = providers.gradleProperty("screenshotsOnly").orElse("")
val screenshotsLanguage = providers.gradleProperty("screenshotsLanguage").orElse("en").map {
    require(it == "en" || it == "es") { "screenshotsLanguage must be en or es, not $it" }
    it
}
val screenshotsTheme = providers.gradleProperty("screenshotsTheme").orElse("light").map {
    require(it == "light" || it == "dark") { "screenshotsTheme must be light or dark, not $it" }
    it
}
// The published images are those in the light theme: the English ones in the directory itself
val screenshotsOut = layout.buildDirectory.dir(screenshotsLanguage.zip(screenshotsTheme) { language, theme ->
    (listOf("screenshots") + listOfNotNull(language.takeIf { it != "en" }, theme.takeIf { it != "light" })
        .joinToString("-")).filter { it.isNotEmpty() }.joinToString("/")
})
intellijPlatformTesting {
    runIde {
        register("runIdeScreenshots") {
            prepareSandboxTask {
                from(screenshotsJar) {
                    into("stau-metro-screenshots/lib")
                }
            }
            task {
                dependsOn(screenshotsProject)
                // Locals, so that the providers do not capture the build script (configuration cache)
                val projectDir = screenshotsProjectDir.map { it.asFile.absolutePath }
                val outDir = screenshotsOut.map { it.asFile.absolutePath }
                val only = screenshotsOnly
                val language = screenshotsLanguage
                val theme = screenshotsTheme
                argumentProviders.add(CommandLineArgumentProvider { listOf(projectDir.get()) })
                jvmArgumentProviders.add(CommandLineArgumentProvider {
                    listOf(
                        "-Dstau.metro.screenshots.out=${outDir.get()}",
                        "-Dstau.metro.screenshots.only=${only.get()}",
                        "-Dstau.metro.screenshots.language=${language.get()}",
                        "-Dstau.metro.screenshots.theme=${theme.get()}",
                        // No Trust Project dialog, and an English IDE whatever the system language
                        "-Didea.trust.all.projects=true",
                        "-Duser.language=en",
                        "-Duser.country=US",
                        // No "IDE error occurred" balloon over the shots: the errors stay in idea.log
                        "-Didea.fatal.error.notification=disabled",
                    )
                })
            }
        }
    }
}

// ./gradlew cliRefreshTest runs the CI command twice, in two starts of a sandbox IDE of its own that share its
// configuration and system directories, over a copy of the sample project of the CLI tests (MetricsCommandTest). Between
// the runs a class is created, another deleted and a third changed on disk. The second run must measure the project as
// it is on disk, not as the file caches of the first start left it, which only a second start of the IDE can show.
// The copy is a Git repository with the sample committed on main, and a class more that no run changes. The changes of
// the second run are committed on a branch, and a class is then created and left uncommitted: a third start measures
// only the files changed since main (--changed-since), with the Git plugin of an IDE that is really headless, which
// the tests, in the unit test mode of the platform, are not. Git runs without the configuration of the machine. The
// first run also writes the accepted hot spots of the project (--update-baseline), which only a really headless IDE,
// where the command turns off saving the settings, shows it can save.
val cliRefreshDir = layout.buildDirectory.dir("cli-refresh")
val cliRefreshProject = tasks.register<Delete>("cliRefreshProject") {
    val dir = cliRefreshDir.get().asFile
    val sample = file("src/test/resources/cli/sample")
    delete(dir)
    doLast {
        val copy = dir.resolve("sample")
        sample.copyRecursively(copy)
        copy.resolve("core/src/demo/core/Steady.java").writeText(
            "package demo.core;\npublic class Steady {\n    public int one() { return 1; }\n}\n"
        )
        val noConfig = dir.resolve("empty.gitconfig").apply { writeText("") }
        fun git(vararg arguments: String) {
            val builder = ProcessBuilder(
                listOf("git", "-c", "user.name=Test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false",
                    "-c", "core.autocrlf=false") + arguments
            ).directory(copy).inheritIO()
            builder.environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            builder.environment()["GIT_CONFIG_GLOBAL"] = noConfig.absolutePath
            val process = try {
                builder.start()
            } catch (e: java.io.IOException) {
                throw GradleException("cliRefreshTest needs the git command on the PATH", e)
            }
            check(process.waitFor() == 0) { "git ${arguments.toList()} failed in $copy" }
        }
        // init -b main would need Git 2.28
        git("init", "-q")
        git("symbolic-ref", "HEAD", "refs/heads/main")
        git("add", ".")
        git("commit", "-q", "-m", "sample")
    }
}
val cliRefreshChange = tasks.register("cliRefreshChange") {
    val sample = cliRefreshDir.get().asFile.resolve("sample")
    doLast {
        // created: a method of cyclomatic complexity 6, an error in gate-profile.xml
        sample.resolve("app/src/demo/app/Tangled.java").writeText(
            """
            package demo.app;
            public class Tangled {
                public int knot(int a, int b) {
                    if (a > 0) { a++; }
                    if (b > 0) { b++; }
                    if (a > b) { a--; }
                    if (a == b) { b--; }
                    if (a < 0 || b < 0) { return 0; }
                    return a + b;
                }
            }
            """.trimIndent()
        )
        // deleted
        check(sample.resolve("core/src/demo/core/Simple.java").delete())
        // changed: a method added to an existing class
        val branchy = sample.resolve("app/src/demo/app/Branchy.java")
        val text = branchy.readText()
        branchy.writeText(text.substring(0, text.lastIndexOf('}')) + "    public int added() { return 1; }\n}\n")
        // committed on a branch, as cliRefreshProject runs Git
        val noConfig = sample.resolveSibling("empty.gitconfig")
        fun git(vararg arguments: String) {
            val builder = ProcessBuilder(
                listOf("git", "-c", "user.name=Test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false",
                    "-c", "core.autocrlf=false") + arguments
            ).directory(sample).inheritIO()
            builder.environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            builder.environment()["GIT_CONFIG_GLOBAL"] = noConfig.absolutePath
            check(builder.start().waitFor() == 0) { "git ${arguments.toList()} failed in $sample" }
        }
        git("checkout", "-q", "-b", "feature")
        git("add", "-A", "app", "core")
        git("commit", "-q", "-m", "change")
        // created and not committed
        sample.resolve("core/src/demo/core/Later.java").writeText(
            "package demo.core;\npublic class Later {\n    public int two() { return 2; }\n}\n"
        )
    }
}
intellijPlatformTesting {
    runIde {
        listOf("First", "Second", "Changed").forEach { run ->
            register("runIdeCliRefresh$run") {
                sandboxDirectory = cliRefreshDir.map { it.dir("sandbox") }
                // Every start on the same configuration and system directories
                prepareSandboxTask {
                    sandboxSuffix = "-cli-refresh"
                    mustRunAfter(cliRefreshProject)
                }
                task {
                    val sample = cliRefreshDir.map { it.dir("sample").asFile.absolutePath }
                    val csv = cliRefreshDir.map { it.file("${run.lowercase()}.csv").asFile.absolutePath }
                    val markdown = cliRefreshDir.map { it.file("${run.lowercase()}.md").asFile.absolutePath }
                    argumentProviders.add(CommandLineArgumentProvider {
                        listOf(
                            "stau-metro", sample.get(), "--profile", "${sample.get()}/gate-profile.xml",
                            "--output", csv.get(),
                        ) + when (run) {
                            "First" -> listOf("--update-baseline")
                            "Changed" -> listOf(
                                "--changed-since", "main", "--output", markdown.get(),
                                // explicit, so that the check does not depend on the variables of GitHub Actions
                                "--link-base", "https://example.com/blob/abc",
                            )
                            else -> listOf()
                        }
                    })
                    jvmArgs("-Djava.awt.headless=true")
                    // The second and third runs fail on the error of Tangled.knot: the check reads what they wrote
                    isIgnoreExitValue = true
                }
            }
        }
    }
}
tasks.named("runIdeCliRefreshFirst") { dependsOn(cliRefreshProject) }
cliRefreshChange { dependsOn("runIdeCliRefreshFirst") }
tasks.named("runIdeCliRefreshSecond") { dependsOn(cliRefreshChange) }
tasks.named("runIdeCliRefreshChanged") { dependsOn("runIdeCliRefreshSecond") }
tasks.register("cliRefreshTest") {
    group = "verification"
    description = "Runs the CI command in three starts of an IDE, with the sources changed between the first two, " +
        "the third over the files changed since main."
    dependsOn("runIdeCliRefreshChanged")
    val dir = cliRefreshDir.get().asFile
    doLast {
        val first = dir.resolve("first.csv").readText()
        check("demo.core.Simple" in first) { "The first run did not measure the sample:\n$first" }
        // the warning of Branchy.grade, accepted by --update-baseline
        val baselineFile = dir.resolve("sample/.idea/stau-metro-baseline.xml")
        val baseline = if (baselineFile.exists()) baselineFile.readText() else "(no file)"
        check("<accepted element=\"demo.app.Branchy.grade(int)\" metric=\"method.cc\" value=\"3\" />" in baseline) {
            "The first run did not write the accepted hot spots:\n$baseline"
        }
        val second = dir.resolve("second.csv").readText()
        check("demo.app.Tangled.knot" in second) { "The second run did not measure a class created since:\n$second" }
        check("demo.app.Branchy.added" in second) { "The second run did not measure a change since:\n$second" }
        check("demo.core.Simple" !in second) { "The second run measured a class deleted since:\n$second" }
        check("demo.core.Steady" in second) { "The second run did not measure a class it did not change:\n$second" }
        val changed = dir.resolve("changed.csv").readText()
        check("demo.app.Tangled.knot" in changed) { "--changed-since did not measure a new file:\n$changed" }
        check("demo.app.Branchy.added" in changed) { "--changed-since did not measure a changed file:\n$changed" }
        check("demo.core.Later" in changed) { "--changed-since did not measure an uncommitted file:\n$changed" }
        check("demo.core.Steady" !in changed) { "--changed-since measured a file that did not change:\n$changed" }
        // the summary of a partial run, with the place of the failing method relative to the project directory
        val summary = dir.resolve("changed.md").readText()
        check("Only the files changed since main" in summary) { "The summary does not say it is partial:\n$summary" }
        // with a link to that line in the commit, from the root of the repository (the sample is one)
        check(
            "| demo.app.Tangled.knot(int, int) | [app/src/demo/app/Tangled.java:3]" +
                "(https://example.com/blob/abc/app/src/demo/app/Tangled.java#L3) |" in summary
        ) {
            "The summary does not list the failing method at its place, linked to the commit:\n$summary"
        }
    }
}

// ./gradlew verifyClasses makes the JVM verify every class of the plugin with the classes of each IDE that verifyPlugin
// checks: the ZIP compiled against 2026.2 also runs in 2026.3, whose tests compile the plugin again and so do not see a
// class that only the published one has wrong. verifyPlugin runs it too, so the CI does. See ClassCheck.
val classCheck: SourceSet = sourceSets.create("classCheck") {
    java.setSrcDirs(listOf("tools/class-check/src/main/java"))
    resources.setSrcDirs(emptyList<Any>())
}
val verifyClasses = tasks.register<JavaExec>("verifyClasses") {
    group = "verification"
    description = "Makes the JVM verify the classes of the plugin with those of every IDE that verifyPlugin checks."
    classpath(classCheck.output.classesDirs)
    mainClass = "stau.metro.classcheck.ClassCheck"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
    // Locals, so that the arguments do not capture the build script (configuration cache)
    val plugin = files(tasks.composedJar)
    val ides = files(tasks.verifyPlugin.map { it.ides })
    inputs.files(plugin).withPropertyName("plugin")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(plugin.singleFile.absolutePath) + ides.map { it.absolutePath }
    })
}
if (platformLine == "262") {
    // Only the ZIP of this line is published. The one compiled against 2026.3 may have the same fault in 2026.2
    tasks.verifyPlugin { dependsOn(verifyClasses) }
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:all,-serial")
}
