package stau.metro.cli;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.cli.MetricsCommandTest.Result;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static stau.metro.cli.MetricsCommandTest.command;

/// The gate of `--scope` over a module, with acceptances under the names that an element could have in the project
/// ([stau.metro.baseline.Acceptances#withProjectKeysOf]): it ends as the gate of the whole project does for that
/// module, so that no value passes for an acceptance that is of another element or of another time. Over a copy of the
/// sample of [MetricsCommandTest], whose `Branchy.grade` of the module app has a complexity of 3, beyond the warning
/// threshold.
public class ScopeAcceptancesCommandTest extends BasePlatformTestCase {

    private static final String BRANCHY = "app/src/demo/app/Branchy.java";
    private static final String GRADE = "demo.app.Branchy.grade(int)";

    private Path workDir;
    private Path project;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        workDir = FileUtil.createTempDirectory("stau-metro-scope-acceptances", null, false).toPath();
        project = workDir.resolve("sample");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.toFile(), project.toFile());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            FileUtil.delete(workDir.toFile());
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    // Accepted by its name alone once no other module had it; the one with the module is of before and nobody pruned it
    public void testAnOldAcceptanceWithTheModuleDoesNotCoverAValueWorseThanTheOneOfNow() throws IOException {
        accept(accepted(GRADE, 2), accepted(GRADE + " [app]", 50));

        assertGate(ExitCode.THRESHOLD_EXCEEDED);
    }

    // The other way round: core has a class of that name, so the one with the module is the one that counts
    public void testTheAcceptanceWithTheModuleCountsWhenAnotherModuleHasTheName() throws IOException {
        final Path namesake = project.resolve("core/src/demo/app/Branchy.java");
        Files.createDirectories(namesake.getParent());
        Files.writeString(namesake, straight());
        accept(accepted(GRADE, 2), accepted(GRADE + " [app]", 50));

        assertGate(ExitCode.OK);
    }

    // The complexity, the only metric of methods of the profile, gives no value to an abstract method: it has no row in
    // the project, so the one of app keeps its name alone
    public void testAnAbstractMethodOfTheOtherModuleDoesNotChangeTheNameOfTheElement() throws IOException {
        final Path namesake = project.resolve("core/src/demo/app/Branchy.java");
        Files.createDirectories(namesake.getParent());
        Files.writeString(namesake,
                "package demo.app;\npublic abstract class Branchy { abstract int grade(int mark); }\n");
        accept(accepted(GRADE, 3));

        assertGate(ExitCode.OK);
    }

    // Accepted when core had the class and app did not, whose own is another one
    public void testAnAcceptanceOfTheOtherModuleDoesNotCoverTheClassOfThisOne() throws IOException {
        final Path namesake = project.resolve("core/src/demo/app/Branchy.java");
        Files.createDirectories(namesake.getParent());
        Files.writeString(namesake, straight());
        accept(accepted(GRADE, 50));

        assertGate(ExitCode.THRESHOLD_EXCEEDED);
    }

    // Accepted when core had a class of that name too, which is gone: the project gives the element its name alone
    public void testAnAcceptanceWithTheModuleDoesNotCountOnceNoOtherModuleHasTheName() throws IOException {
        accept(accepted(GRADE + " [app]", 50));

        assertGate(ExitCode.THRESHOLD_EXCEEDED);
    }

    public void testAnAcceptanceWithTheModuleDoesNotCoverAValueWorseThanTheSnapshot() throws IOException {
        final Path branchy = project.resolve(BRANCHY);
        final String branches = Files.readString(branchy);
        Files.writeString(branchy, straight());
        accept(accepted(GRADE + " [app]", 50));
        final Path snapshot = workDir.resolve("whole.met");
        command(project.toString(), "--profile", profile(), "--output", snapshot.toString());
        assertTrue(Files.exists(snapshot));
        Files.writeString(branchy, branches);

        assertGate(ExitCode.WORSE_THAN_BASELINE, "--baseline", snapshot.toString());
    }

    // The value of core was accepted by its name alone when app had no such class. The snapshot of the project names
    // both with their module, and that of app has got worse since
    public void testAnAcceptanceOfTheOtherModuleDoesNotCoverAValueWorseThanTheSnapshot() throws IOException {
        final Path branchy = project.resolve(BRANCHY);
        final String branches = Files.readString(branchy);
        final Path namesake = project.resolve("core/src/demo/app/Branchy.java");
        Files.createDirectories(namesake.getParent());
        Files.writeString(namesake, branches);
        Files.writeString(branchy, straight());
        accept(accepted(GRADE, 3));
        final Path snapshot = workDir.resolve("whole.met");
        command(project.toString(), "--profile", profile(), "--output", snapshot.toString());
        assertTrue(Files.exists(snapshot));
        Files.writeString(branchy, branches);

        assertGate(ExitCode.WORSE_THAN_BASELINE, "--baseline", snapshot.toString());
    }

    // The gate of the module, and that of the whole project, end the same way
    private void assertGate(ExitCode expected, String... options) {
        for (List<String> scope : List.of(List.<String>of(), List.of("--scope", "module:app"))) {
            final List<String> arguments = new ArrayList<>(
                    List.of(project.toString(), "--profile", profile(), "--fail-on-warnings"));
            arguments.addAll(List.of(options));
            arguments.addAll(scope);
            final Result result = command(arguments.toArray(String[]::new));
            assertEquals(scope + " " + result, expected, result.exitCode());
        }
    }

    private static String straight() {
        return """
                package demo.app;
                public class Branchy {
                    int grade(int mark) {
                        return mark;
                    }
                }
                """;
    }

    private static String accepted(String element, int value) {
        return "<accepted element=\"" + element + "\" metric=\"method.cc\" value=\"" + value + "\" />";
    }

    private void accept(String... accepted) throws IOException {
        Files.writeString(project.resolve(".idea/stau-metro-baseline.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    %s
                  </component>
                </project>
                """.formatted(String.join("\n    ", accepted)));
    }

    private String profile() {
        return project.resolve("gate-profile.xml").toString();
    }
}
