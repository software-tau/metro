package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;

import java.util.List;
import java.util.Map;

/// A run knows the module and the package of each class and method it measured, also where the key does not tell them.
public class ElementPlacesTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String APP = LightProjectDescriptor.TEST_MODULE_NAME;
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    private VirtualFile libSrc;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB + "_src");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private MetricsRun calculate() {
        return BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("p", ClassMetrics.NUM_OPERATIONS_ADDED, MethodMetrics.LINES_OF_CODE),
                60_000);
    }

    private void addToLib(String path, String text) {
        VfsTestUtil.createFile(libSrc, path, text);
    }

    public void testAClassInsideAnotherIsInThePackageOfItsFile() {
        myFixture.addFileToProject("com/acme/Order.java", """
                package com.acme;
                public class Order {
                    static class Line { void add() { } }
                }
                """);
        myFixture.addFileToProject("Loose.java", "public class Loose { void run() { } }");

        final ElementPlaces places = ElementPlaces.of(calculate());

        final ElementPlace acme = new ElementPlace(APP, "com.acme");
        assertEquals(acme, places.placeOf(MetricLevel.CLASS, "com.acme.Order"));
        assertEquals(acme, places.placeOf(MetricLevel.CLASS, "com.acme.Order.Line"));
        assertEquals(acme, places.placeOf(MetricLevel.METHOD, "com.acme.Order.Line.add()"));
        assertEquals(new ElementPlace(APP, ""), places.placeOf(MetricLevel.CLASS, "Loose"));
        assertNull("not in the run", places.placeOf(MetricLevel.CLASS, "com.acme.Other"));
        assertNull("a package is not in a file", places.placeOf(MetricLevel.PACKAGE, "com.acme"));
        assertFalse(places.hasSeveralModules());
    }

    // The row of each class has a key with its module, given when the second one came: the place goes with it
    public void testTheSameClassInTwoModulesHasThePlaceOfEach() {
        myFixture.addFileToProject("com/acme/Util.java", "package com.acme; public class Util { void a() { } }");
        myFixture.addFileToProject("com/acme/app/Main.java", "package com.acme.app; class Main { void b() { } }");
        addToLib("com/acme/Util.java", "package com.acme; public class Util { void a() { } }");

        final MetricsRun run = calculate();
        final ElementPlaces places = ElementPlaces.of(run);

        assertTrue(places.hasSeveralModules());
        assertEquals(new ElementPlace(APP, "com.acme"),
                places.placeOf(MetricLevel.CLASS, "com.acme.Util [" + APP + "]"));
        assertEquals(new ElementPlace(LIB, "com.acme"),
                places.placeOf(MetricLevel.CLASS, "com.acme.Util [" + LIB + "]"));
        assertEquals(List.of(APP, LIB).stream().sorted().toList(), places.modulesOf("com.acme"));
        assertEquals(List.of(APP), places.modulesOf("com.acme.app"));
        assertEquals("a package with nothing of its own has those under it",
                List.of(APP, LIB).stream().sorted().toList(), places.modulesOf("com"));
        assertEquals(List.of(), places.modulesOf("com.ac"));

        // The run with the rows shown by the tables, a copy, keeps them
        final String ofLib = "com.acme.Util [" + LIB + "]";
        final ElementPlaces copied = ElementPlaces.of(run.withRows(Map.of(MetricLevel.CLASS, List.of(ofLib))));
        assertEquals(new ElementPlace(LIB, "com.acme"), copied.placeOf(MetricLevel.CLASS, ofLib));
    }
}
