package stau.metro.projectview;

import com.intellij.ide.projectView.PresentationData;
import com.intellij.ide.projectView.ProjectViewNode;
import com.intellij.ide.projectView.ViewSettings;
import com.intellij.ide.projectView.impl.nodes.ClassTreeNode;
import com.intellij.ide.projectView.impl.nodes.PackageElement;
import com.intellij.ide.projectView.impl.nodes.PackageElementNode;
import com.intellij.ide.projectView.impl.nodes.ProjectViewModuleNode;
import com.intellij.ide.projectView.impl.nodes.PsiDirectoryNode;
import com.intellij.ide.projectView.impl.nodes.PsiFileNode;
import com.intellij.ide.util.treeView.PresentableNodeDescriptor;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiPackage;
import com.intellij.testFramework.LeakHunter;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.SimpleTextAttributes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.idea.projectView.KtClassOrObjectTreeNode;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.ExtraModulesDescriptor;
import stau.metro.testutil.TestMetric;
import stau.metro.thresholds.Severity;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/// MTR-167: the marks of the hot spots of a run in the Project view, where each one goes, the acceptances that hide
/// them, the nodes that show them, and the runs, acceptances and settings they follow.
public class HotSpotMarksTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    // A project of its own: the test module and the module lib, with a package p of its own
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    // Above 10 a warning, above 20 an error
    private static final Metric METHOD = new TestMetric("test.method", "Method metric", "MM", MetricLevel.METHOD);
    // Above 0 an error
    private static final Metric PACKAGE = new TestMetric("test.package", "Package metric", "PM", MetricLevel.PACKAGE);
    // Above 5 a warning
    private static final Metric MODULE = new TestMetric("test.module", "Module metric", "MOD", MetricLevel.MODULE);
    private static final Metric PROJECT = new TestMetric("test.project", "Project metric", "PRJ", MetricLevel.PROJECT);

    private StauMetroConfig config;
    private boolean savedOption;
    private VirtualFile libSrc;
    private PsiJavaFile a;
    private PsiJavaFile b;
    private PsiJavaFile c;
    private MetricsProfile profile;
    private MetricsRun run;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        config = StauMetroConfig.getInstance();
        savedOption = config.isMarkHotSpotsInProjectView();
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB + "_src");
        assertNotNull(libSrc);
        a = (PsiJavaFile) myFixture.addFileToProject("p/q/A.java",
                "package p.q; public class A { void hot() {} void mild() {} }");
        b = (PsiJavaFile) myFixture.addFileToProject("p/B.java", "package p; public class B { void warm() {} }");
        c = (PsiJavaFile) myFixture.addFileToProject("p/C.java", "package p; public class C { void cool() {} }");
        // The package p of the module lib, with nothing beyond a threshold
        VfsTestUtil.createFile(libSrc, "p/L.java", "package p; public class L { void calm() {} }");
        profile = profile();
        run = new MetricsRun();
        run.record(METHOD, method(a, "hot"), 25);
        run.record(METHOD, method(a, "mild"), 5);
        run.record(METHOD, method(b, "warm"), 12);
        run.record(METHOD, method(c, "cool"), 3);
        run.record(PACKAGE, psiPackage("p"), 1);
        run.record(PACKAGE, psiPackage("p.q"), 0);
        run.record(MODULE, getModule(), 7);
        run.record(PROJECT, getProject(), 100);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            // The light project, its acceptances and its service outlive the test
            final ProjectBaseline baseline = ProjectBaseline.getInstance(getProject());
            baseline.remove(baseline.getAcceptances().all().stream().map(Acceptance::key).toList());
            config.setMarkHotSpotsInProjectView(false);
            HotSpotMarks.optionChangedInOpenProjects(project -> null);
            config.setMarkHotSpotsInProjectView(savedOption);
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            run = null;
            super.tearDown();
        }
    }

    private static MetricsProfile profile() {
        final MetricInstance method = new MetricInstance(METHOD);
        method.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        method.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(20));
        final MetricInstance pkg = new MetricInstance(PACKAGE);
        pkg.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(0));
        final MetricInstance module = new MetricInstance(MODULE);
        module.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(5));
        final MetricInstance project = new MetricInstance(PROJECT);
        project.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(1));
        return new MetricsProfile("Project view marks", List.of(method, pkg, module, project));
    }

    private static PsiMethod method(PsiJavaFile file, String name) {
        return file.getClasses()[0].findMethodsByName(name, false)[0];
    }

    private PsiPackage psiPackage(String name) {
        final PsiPackage found = JavaPsiFacade.getInstance(getProject()).findPackage(name);
        assertNotNull(name, found);
        return found;
    }

    private Module lib() {
        final Module lib = ModuleManager.getInstance(getProject()).findModuleByName(LIB);
        assertNotNull(lib);
        return lib;
    }

    private String methodKey(String name) {
        return Arrays.stream(run.getResults(MetricLevel.METHOD).getMeasuredObjects())
                .filter(key -> key.contains("." + name + "(")).findFirst().orElseThrow();
    }

    private Marks marks(MetricsRun of, Acceptances acceptances) {
        return ReadAction.compute(() -> HotSpotPlaces.of(getProject(), of, profile)).marks(acceptances);
    }

    private Marks marks(Acceptances acceptances) {
        return marks(run, acceptances);
    }

    private VirtualFile folder(String path) {
        final VirtualFile found = myFixture.findFileInTempDir(path);
        assertNotNull(path, found);
        return found;
    }

    private VirtualFile contentRoot() {
        return ModuleRootManager.getInstance(getModule()).getContentRoots()[0];
    }

    private static Marks.Mark mark(Severity severity, int hotSpots) {
        return new Marks.Mark(severity, hotSpots);
    }

    private void waitForMarks() throws Exception {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        final Future<?> filtering = service().getFilterTask();
        if (filtering != null) {
            filtering.get(10, TimeUnit.SECONDS);
        }
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }

    private HotSpotMarks service() {
        return HotSpotMarks.getInstance(getProject());
    }

    public void testEachHotSpotIsMarkedInItsFileFoldersPackagesAndModule() {
        final Marks marks = marks(Acceptances.NONE);

        assertEquals(mark(Severity.ERROR, 1), marks.ofFile(a.getVirtualFile()));
        assertEquals(mark(Severity.WARNING, 1), marks.ofFile(b.getVirtualFile()));
        assertNull("no value beyond a threshold", marks.ofFile(c.getVirtualFile()));
        assertEquals(mark(Severity.ERROR, 1), marks.ofFile(folder("p/q")));
        // hot() below it, warm() and the package p itself
        assertEquals(mark(Severity.ERROR, 3), marks.ofFile(folder("p")));
        // and the module, in its content root; the project has no node
        assertEquals(mark(Severity.ERROR, 4), marks.ofFile(contentRoot()));
        assertNull(marks.ofFile(contentRoot().getParent()));
        assertEquals(mark(Severity.ERROR, 1), marks.ofPackage("p.q"));
        assertEquals(mark(Severity.ERROR, 3), marks.ofPackage("p"));
        assertEquals(mark(Severity.ERROR, 4), marks.ofModule(getModule().getName()));
        // the package p spans both modules: in lib only its own row is marked, not what the test module has in it
        assertEquals(mark(Severity.ERROR, 3), marks.ofPackage(getModule().getName(), "p"));
        assertEquals(mark(Severity.ERROR, 1), marks.ofPackage(LIB, "p"));
        assertNull(marks.ofPackage(LIB, "p.q"));
        assertEquals(mark(Severity.ERROR, 1), marks.ofModule(LIB));
        assertNull(marks.ofFile(libSrc.findFileByRelativePath("p/L.java")));
    }

    // MTR-167 review: the Module of a run is disposed by a new sync of the build; the module is found by its name
    public void testAModuleIsFoundByTheNameOfItsRow() {
        final MetricsRun withoutTheModule = new MetricsRun();
        withoutTheModule.getResults(MetricLevel.MODULE).postValue(MODULE, LIB, 9);
        withoutTheModule.getResults(MetricLevel.MODULE).postValue(MODULE, "a module removed since", 9);

        final Marks marks = marks(withoutTheModule, Acceptances.NONE);

        assertEquals(mark(Severity.WARNING, 1), marks.ofModule(LIB));
        assertEquals(mark(Severity.WARNING, 1), marks.ofFile(libSrc));
        assertEquals(mark(Severity.WARNING, 1), marks.ofModule("a module removed since"));
        assertNull(marks.ofFile(contentRoot()));
    }

    public void testAnAcceptedValueIsNotMarkedAndAWorseOneIs() {
        final Acceptances accepted = Acceptances.of(List.of(new Acceptance(METHOD, methodKey("hot"), 25, null)));

        final Marks marks = marks(accepted);

        assertNull(marks.ofFile(a.getVirtualFile()));
        assertNull(marks.ofFile(folder("p/q")));
        assertNull(marks.ofPackage("p.q"));
        assertEquals(mark(Severity.ERROR, 2), marks.ofFile(folder("p")));
        assertEquals(mark(Severity.ERROR, 3), marks.ofModule(getModule().getName()));

        final Marks worse = marks(Acceptances.of(List.of(new Acceptance(METHOD, methodKey("hot"), 22, null))));
        assertEquals(mark(Severity.ERROR, 1), worse.ofFile(a.getVirtualFile()));
    }

    // The run is not one of the whole project, so it does not know whether another module has a method of that name:
    // one accepted under the key that the project gives it then is accepted, and that of the other module is not
    public void testAValueAcceptedUnderTheKeyOfTheProjectIsNotMarked() {
        final VirtualFile file = b.getVirtualFile();
        final String key = methodKey("warm");
        assertEquals(mark(Severity.WARNING, 1), marks(Acceptances.NONE).ofFile(file));

        assertNull(marks(Acceptances.of(List.of(new Acceptance(METHOD, key + " [" + getModule().getName() + "]", 12,
                null)))).ofFile(file));
        assertEquals(mark(Severity.WARNING, 1), marks(Acceptances.of(List.of(
                new Acceptance(METHOD, key + " [" + LIB + "]", 12, null)))).ofFile(file));
    }

    public void testWithoutHotSpotsNothingIsMarked() {
        final MetricsRun quiet = new MetricsRun();
        quiet.record(METHOD, method(c, "cool"), 3);
        final HotSpotPlaces places = ReadAction.compute(() -> HotSpotPlaces.of(getProject(), quiet, profile));
        assertSame(HotSpotPlaces.NONE, places);
        assertSame(Marks.NONE, places.marks(Acceptances.NONE));
        assertTrue(Marks.NONE.isEmpty());
    }

    // The folders, files, packages and modules, and the class shown in place of its file; not a class inside a file
    // node, which would get the mark of the whole file, nor a package of a library or of another module
    public void testTheNodesMarkedAreThoseThatStandForAFileFolderPackageOrModule() {
        final Marks marks = marks(Acceptances.NONE);
        final ViewSettings settings = ViewSettings.DEFAULT;
        final PsiDirectory p = a.getContainingDirectory().getParentDirectory();
        assertNotNull(p);
        final PsiDirectoryNode folderNode = new PsiDirectoryNode(getProject(), p, settings);
        final PsiFileNode fileNode = new PsiFileNode(getProject(), a, settings);
        final PsiClass classA = a.getClasses()[0];
        final ClassTreeNode inPlaceOfItsFile = new ClassTreeNode(getProject(), classA, settings);
        inPlaceOfItsFile.setParent(new PsiDirectoryNode(getProject(), a.getContainingDirectory(), settings));
        final ClassTreeNode insideItsFile = new ClassTreeNode(getProject(), classA, settings);
        insideItsFile.setParent(fileNode);
        final ClassTreeNode withoutParent = new ClassTreeNode(getProject(), classA, settings);
        final ProjectViewModuleNode moduleNode = new ProjectViewModuleNode(getProject(), getModule(), settings);

        assertEquals(mark(Severity.ERROR, 3), marks.of(folderNode));
        assertEquals(mark(Severity.ERROR, 1), marks.of(fileNode));
        assertEquals(mark(Severity.ERROR, 1), marks.of(inPlaceOfItsFile));
        assertNull(marks.of(insideItsFile));
        assertNull(marks.of(withoutParent));
        assertEquals(mark(Severity.ERROR, 4), marks.of(moduleNode));
        assertNull(Marks.NONE.of(fileNode));

        // The Packages view: without the modules, within the module of the node, and never a package of a library
        assertEquals(mark(Severity.ERROR, 3), marks.of(packageNode(null, "p", false)));
        assertEquals(mark(Severity.ERROR, 3), marks.of(packageNode(getModule(), "p", false)));
        assertEquals(mark(Severity.ERROR, 1), marks.of(packageNode(lib(), "p", false)));
        assertNull(marks.of(packageNode(lib(), "p.q", false)));
        assertNull(marks.of(packageNode(getModule(), "p", true)));
        assertNull(marks.of(packageNode(null, "p", true)));
    }

    private PackageElementNode packageNode(Module module, String name, boolean library) {
        return new PackageElementNode(getProject(), new PackageElement(module, psiPackage(name), library),
                ViewSettings.DEFAULT);
    }

    // A Kotlin class named like its file is shown in place of it; one of several classes of a file is not marked
    public void testAKotlinClassInPlaceOfItsFileIsMarked() {
        final KtFile file = (KtFile) myFixture.addFileToProject("k/K.kt", "package k\nclass K { fun f() {} }\n");
        final KtClassOrObject classK = (KtClassOrObject) file.getDeclarations().get(0);
        final KtNamedFunction f = (KtNamedFunction) classK.getDeclarations().get(0);
        final MetricsRun kotlinRun = new MetricsRun();
        kotlinRun.record(METHOD, "k.K.f()", f, 30, 1);
        final Marks marks = marks(kotlinRun, Acceptances.NONE);
        final ViewSettings settings = ViewSettings.DEFAULT;

        final KtClassOrObjectTreeNode inPlaceOfItsFile = new KtClassOrObjectTreeNode(getProject(), classK, settings);
        inPlaceOfItsFile.setParent(new PsiDirectoryNode(getProject(), file.getContainingDirectory(), settings));
        final KtClassOrObjectTreeNode insideItsFile = new KtClassOrObjectTreeNode(getProject(), classK, settings);
        insideItsFile.setParent(new PsiFileNode(getProject(), file, settings));

        assertEquals(mark(Severity.ERROR, 1), marks.ofFile(file.getVirtualFile()));
        assertEquals(mark(Severity.ERROR, 1), marks.of(inPlaceOfItsFile));
        assertNull(marks.of(insideItsFile));
        assertEquals(mark(Severity.ERROR, 1), marks.ofPackage("k"));
    }

    public void testWithoutARunTheDecoratorDoesNothing() {
        config.setMarkHotSpotsInProjectView(true);
        assertTrue(service().getMarks().isEmpty());

        final PresentationData data = decorate(new PsiFileNode(getProject(), a, ViewSettings.DEFAULT));

        assertEquals(List.of(), data.getColoredText());
        assertEquals("A.java", data.getPresentableText());
    }

    public void testTheDecoratorShowsHowManyHotSpotsAfterTheName() throws Exception {
        config.setMarkHotSpotsInProjectView(true);
        MetricsRunListener.publish(getProject(), run, profile);
        waitForMarks();

        final PresentationData error = decorate(new PsiFileNode(getProject(), a, ViewSettings.DEFAULT));
        final PresentationData warning = decorate(new PsiFileNode(getProject(), b, ViewSettings.DEFAULT));
        final PresentationData none = decorate(new PsiFileNode(getProject(), c, ViewSettings.DEFAULT));
        final PresentationData folder = decorate(new PsiDirectoryNode(getProject(),
                a.getContainingDirectory().getParentDirectory(), ViewSettings.DEFAULT));

        assertEquals(List.of("A.java", " 1 hot spot"), texts(error));
        assertEquals(SimpleTextAttributes.REGULAR_ATTRIBUTES, error.getColoredText().get(0).getAttributes());
        assertNotSame(SimpleTextAttributes.GRAYED_ATTRIBUTES, error.getColoredText().get(1).getAttributes());
        assertEquals(List.of("B.java", " 1 hot spot"), texts(warning));
        assertEquals(SimpleTextAttributes.GRAYED_ATTRIBUTES, warning.getColoredText().get(1).getAttributes());
        assertEquals(List.of(), none.getColoredText());
        assertEquals(List.of("p", " 3 hot spots"), texts(folder));
    }

    // A node whose name is already in fragments keeps them, and gets the mark after them
    public void testTheDecoratorKeepsTheFragmentsOfTheName() throws Exception {
        config.setMarkHotSpotsInProjectView(true);
        MetricsRunListener.publish(getProject(), run, profile);
        waitForMarks();
        final PresentationData data = new PresentationData();
        data.addText("A", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
        data.addText(".java", SimpleTextAttributes.REGULAR_ATTRIBUTES);

        new HotSpotDecorator().decorate(new PsiFileNode(getProject(), a, ViewSettings.DEFAULT), data);

        assertEquals(List.of("A", ".java", " 1 hot spot"), texts(data));
    }

    public void testWithTheOptionOffTheDecoratorDoesNothing() throws Exception {
        config.setMarkHotSpotsInProjectView(true);
        MetricsRunListener.publish(getProject(), run, profile);
        waitForMarks();
        assertFalse(service().getMarks().isEmpty());

        // read for every node: off, the marks still kept are not shown
        config.setMarkHotSpotsInProjectView(false);
        assertEquals(List.of(), decorate(new PsiFileNode(getProject(), a, ViewSettings.DEFAULT)).getColoredText());

        // and told, the hot spots and the marks go
        HotSpotMarks.optionChangedInOpenProjects(project -> null);
        assertTrue(service().getMarks().isEmpty());
        assertTrue(service().getPlaces().isEmpty());

        // nor is a run taken while it is off: switched on, the next run brings the marks
        MetricsRunListener.publish(getProject(), run, profile);
        waitForMarks();
        assertTrue(service().getPlaces().isEmpty());
        config.setMarkHotSpotsInProjectView(true);
        HotSpotMarks.optionChangedInOpenProjects(project -> null);
        waitForMarks();
        assertTrue(service().getMarks().isEmpty());
    }

    // Accepting a hot spot, or removing the acceptance, filters the hot spots kept again, without the run; a newer run
    // replaces them
    public void testTheMarksFollowTheAcceptancesWithoutTheRunAndTheLastRun() throws Exception {
        config.setMarkHotSpotsInProjectView(true);
        MetricsRunListener.publish(getProject(), run, profile);
        waitForMarks();
        assertEquals(mark(Severity.ERROR, 1), service().getMarks().ofFile(a.getVirtualFile()));
        LeakHunter.checkLeak(service(), MetricsRun.class);

        final ProjectBaseline baseline = ProjectBaseline.getInstance(getProject());
        final Acceptance accepted = new Acceptance(METHOD, methodKey("hot"), 25, null);
        baseline.accept(List.of(accepted));
        waitForMarks();
        assertNull(service().getMarks().ofFile(a.getVirtualFile()));
        assertEquals(mark(Severity.ERROR, 2), service().getMarks().ofFile(folder("p")));

        baseline.remove(List.of(accepted.key()));
        waitForMarks();
        assertEquals(mark(Severity.ERROR, 1), service().getMarks().ofFile(a.getVirtualFile()));

        final MetricsRun newer = new MetricsRun();
        newer.record(METHOD, method(c, "cool"), 15);
        MetricsRunListener.publish(getProject(), newer, profile);
        waitForMarks();
        assertNull(service().getMarks().ofFile(a.getVirtualFile()));
        assertEquals(mark(Severity.WARNING, 1), service().getMarks().ofFile(c.getVirtualFile()));

        // a run without hot spots takes the marks away
        final MetricsRun quiet = new MetricsRun();
        quiet.record(METHOD, method(c, "cool"), 3);
        MetricsRunListener.publish(getProject(), quiet, profile);
        waitForMarks();
        assertTrue(service().getMarks().isEmpty());
    }

    // The marks of a run are still being worked out when the next one ends without hot spots
    public void testTheMarksOfAnOlderRunAreDropped() throws Exception {
        config.setMarkHotSpotsInProjectView(true);
        assertTrue(service().getMarks().isEmpty());
        final HotSpotPlaces older = ReadAction.computeBlocking(() -> HotSpotPlaces.of(getProject(), run, profile));

        service().placed(older);
        service().placed(HotSpotPlaces.NONE);
        waitForMarks();

        assertTrue(service().getMarks().isEmpty());
    }

    private static PresentationData decorate(ProjectViewNode<?> node) {
        final PresentationData data = new PresentationData();
        data.setPresentableText(node.getVirtualFile() == null ? "" : node.getVirtualFile().getName());
        new HotSpotDecorator().decorate(node, data);
        return data;
    }

    private static List<String> texts(PresentationData data) {
        return data.getColoredText().stream().map(PresentableNodeDescriptor.ColoredFragment::getText).toList();
    }
}
