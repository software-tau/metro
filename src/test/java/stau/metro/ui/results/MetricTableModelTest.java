package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.module.ModuleType;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.concurrency.AsyncPromise;
import org.jetbrains.concurrency.CancellablePromise;
import stau.metro.core.MetricLevel;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.settings.MetricTableSpecification;
import stau.metro.testutil.Profiles;
import stau.metro.testutil.TestMetric;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class MetricTableModelTest extends BasePlatformTestCase {

    // The profile the results are shown with
    private static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    public void testElementTextIsTheFileTypeDescriptionOnlyWhenThereIsAnOriginal() {
        final MetricDefinition files = FileTypeMetrics.NUM_FILES;
        final MetricsResult results = new MetricsResult();
        results.postValue(files, "JAVA", 3.0);
        results.postValue(files, "OTHER", 1.0);
        results.setOriginalForMeasuredObject("JAVA", JavaFileType.INSTANCE);

        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.FILE_TYPE, new MetricTableSpecification(),
                        selectedProfile());

        int javaRows = 0;
        int otherRows = 0;
        for (int row = 0; row < model.getRowCount(); row++) {
            final Object key = model.getValueAt(row, 0);
            if ("JAVA".equals(key)) {
                javaRows++;
                assertEquals(JavaFileType.INSTANCE.getDescription(), model.getElementText(row, "JAVA"));
            } else if ("OTHER".equals(key)) {
                otherRows++;
                assertEquals("OTHER", model.getElementText(row, "OTHER"));
            }
        }
        assertEquals(1, javaRows);
        assertEquals(1, otherRows);
    }

    public void testHasSnapshotForNeedsValuesInBothResults() {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricDefinition nbd = MethodMetrics.NESTING_DEPTH;
        final MetricsResult current = new MetricsResult();
        current.postValue(cc, "A.m()", 3.0);
        current.postValue(nbd, "A.m()", 2.0);
        final MetricsResult previous = new MetricsResult();
        previous.postValue(cc, "A.m()", 1.0);
        final MetricTableModel model =
                new MetricTableModel(current, MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());

        assertFalse(model.hasSnapshotFor(cc));
        model.setSnapshotResults(previous);
        assertTrue(model.hasSnapshotFor(cc));
        assertFalse(model.hasSnapshotFor(nbd));   // the snapshot has no values of it

        final MetricsResult wider = new MetricsResult();
        wider.postValue(cc, "A.m()", 1.0);
        wider.postValue(nbd, "A.m()", 1.0);
        final MetricsResult narrower = new MetricsResult();
        narrower.postValue(cc, "A.m()", 3.0);
        final MetricTableModel other = new MetricTableModel(narrower, MetricLevel.METHOD,
                new MetricTableSpecification(), selectedProfile());
        other.setSnapshotResults(wider);
        assertFalse(other.hasSnapshotFor(nbd));   // the current results have no values of it
    }

    public void testDiffWithMoreMetricsThanCurrentRun() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult current = new MetricsResult();
        current.postValue(loc, "A.m()", 3.0);
        final MetricsResult previous = new MetricsResult();
        previous.postValue(loc, "A.m()", 2.0);
        previous.postValue(cc, "A.m()", 1.0);

        final MetricTableModel model =
                new MetricTableModel(current, MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());
        model.setSnapshotResults(previous);

        assertEquals(3, model.getColumnCount());
        for (int column = 0; column < model.getColumnCount(); column++) {
            assertNotNull(model.getColumnName(column));
            model.getValueAt(0, column);
        }
    }

    // What the footer shows: the name of the row in the element column; a value without a snapshot, a pair with one
    public void testSummaryValuesAreValuesWithoutASnapshotAndPairsWithOne() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricsResult current = new MetricsResult();
        current.postValue(loc, "A.a()", 3.0);
        current.postValue(loc, "A.b()", 5.0);
        final MetricsResult previous = new MetricsResult();
        previous.postValue(loc, "A.a()", 1.0);
        previous.postValue(loc, "A.b()", 2.0);
        final MetricTableModel model =
                new MetricTableModel(current, MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());
        final int column = columns(model).indexOf("method.loc");

        assertEquals(2, model.getRowCount());
        assertTrue(model.hasSummaryRows());
        assertEquals(8.0, model.getSummaryValueAt(column, true));
        assertEquals(4.0, model.getSummaryValueAt(column, false));
        assertEquals(MetroBundle.message("ui.table.row-total"),
                model.getSummaryValueAt(model.getElementColumn(), true));
        assertEquals(MetroBundle.message("ui.table.row-mean"),
                model.getSummaryValueAt(model.getElementColumn(), false));

        model.setSnapshotResults(previous);
        assertEquals(Pair.create(8.0, 3.0), model.getSummaryValueAt(column, true));
        assertEquals(Pair.create(4.0, 1.5), model.getSummaryValueAt(column, false));
    }

    public void testASingleRowHasNoSummary() {
        final MetricsResult results = new MetricsResult();
        results.postValue(MethodMetrics.LINES_OF_CODE, "A.a()", 3.0);
        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());
        assertFalse(model.hasSummaryRows());

        model.setResults(new MetricsResult());
        assertFalse(model.hasSummaryRows());
    }

    // MTR-40: the Total and the Average are those of the scope, the whole run, when the rows are only some of it
    public void testTheSummaryIsOfTheScopeWhenTheRowsAreOnlySomeOfIt() {
        final MetricsResult scope = new MetricsResult();
        scope.postValue(MethodMetrics.LINES_OF_CODE, "A.a()", 3.0);
        scope.postValue(MethodMetrics.LINES_OF_CODE, "A.b()", 5.0);
        final MetricsResult shown = new MetricsResult();
        shown.postValue(MethodMetrics.LINES_OF_CODE, "A.b()", 5.0);
        final MetricTableModel model = new MetricTableModel(shown, scope, MetricLevel.METHOD,
                new MetricTableSpecification(), selectedProfile());
        int column = 0;
        while (!"method.loc".equals(model.getColumnId(column))) {
            column++;
        }

        assertEquals(1, model.getRowCount());
        assertTrue(model.hasSummaryRows());
        assertEquals(8.0, model.getSummaryValueAt(column, true));
        assertEquals(4.0, model.getSummaryValueAt(column, false));
        assertSame(shown, model.getResults());
        assertSame(scope, model.getScopeResults());

        model.setResults(new MetricsResult(), null, scope, null);   // no row shown: no footer
        assertFalse(model.hasSummaryRows());

        model.setResults(shown);   // rows and scope are the same again
        assertSame(shown, model.getScopeResults());
        assertFalse(model.hasSummaryRows());
    }

    // MTR-153: the footer asks for the rows on every paint, and the elements of the scope are not counted again for each
    public void testTheScopeIsCountedOnceForTheResultsItIsCountedOn() {
        final int[] reads = {0};
        final MetricsResult scope = new MetricsResult() {
            @Override
            public String[] getMeasuredObjects() {
                reads[0]++;
                return super.getMeasuredObjects();
            }
        };
        scope.postValue(MethodMetrics.LINES_OF_CODE, "A.a()", 3.0);
        scope.postValue(MethodMetrics.LINES_OF_CODE, "A.b()", 5.0);
        final MetricsResult shown = new MetricsResult();
        shown.postValue(MethodMetrics.LINES_OF_CODE, "A.b()", 5.0);
        final MetricTableModel model = new MetricTableModel(shown, scope, MetricLevel.METHOD,
                new MetricTableSpecification(), selectedProfile());

        assertTrue(model.hasSummaryRows());
        final int afterFirst = reads[0];
        for (int i = 0; i < 50; i++) {
            assertTrue(model.hasSummaryRows());
        }
        assertEquals(afterFirst, reads[0]);

        // a name filter, a sort and a hidden column leave the scope as it is
        model.setNameFilter("zzz");
        assertFalse(model.hasSummaryRows());
        model.setNameFilter("");
        assertTrue(model.hasSummaryRows());

        // other results or another scope are counted again
        final MetricsResult one = new MetricsResult();
        one.postValue(MethodMetrics.LINES_OF_CODE, "A.b()", 5.0);
        model.setResults(shown, null, one, null);
        assertFalse(model.hasSummaryRows());
        model.setResults(shown, null, scope, null);
        assertTrue(model.hasSummaryRows());

        // a snapshot with other elements widens the scope
        final MetricsResult same = new MetricsResult();
        same.postValue(MethodMetrics.LINES_OF_CODE, "A.b()", 5.0);
        model.setResults(shown, null, same, null);
        assertFalse(model.hasSummaryRows());
        final MetricsResult snapshot = new MetricsResult();
        snapshot.postValue(MethodMetrics.LINES_OF_CODE, "A.old()", 1.0);
        model.setSnapshotResults(snapshot);
        assertTrue(model.hasSummaryRows());
    }

    public void testElementIconsOfFileTypesAndModules() {
        final MetricsResult fileTypes = new MetricsResult();
        fileTypes.postValue(FileTypeMetrics.NUM_FILES, "JAVA", 3.0);
        fileTypes.postValue(FileTypeMetrics.NUM_FILES, "OTHER", 1.0);
        fileTypes.setOriginalForMeasuredObject("JAVA", JavaFileType.INSTANCE);
        final MetricTableModel fileModel = new MetricTableModel(fileTypes, MetricLevel.FILE_TYPE,
                new MetricTableSpecification(), selectedProfile());

        assertEquals(2, fileModel.getRowCount());
        for (int row = 0; row < 2; row++) {
            final Object name = fileModel.getValueAt(row, fileModel.getElementColumn());
            assertEquals("JAVA".equals(name) ? JavaFileType.INSTANCE.getIcon() : null, fileModel.getElementIcon(row));
        }

        final MetricsResult modules = new MetricsResult();
        modules.postValue(ModuleMetrics.LINES_OF_CODE, "m1", 3.0);
        modules.postValue(ModuleMetrics.LINES_OF_CODE, "m2", 1.0);
        modules.setOriginalForMeasuredObject("m1", getModule());
        final MetricTableModel moduleModel = new MetricTableModel(modules, MetricLevel.MODULE,
                new MetricTableSpecification(), selectedProfile());
        for (int row = 0; row < 2; row++) {
            final Object name = moduleModel.getValueAt(row, moduleModel.getElementColumn());
            assertEquals("m1".equals(name) ? ModuleType.get(getModule()).getIcon() : null,
                    moduleModel.getElementIcon(row));
        }
    }

    private static MetricsResult methods() {
        final MetricsResult methods = new MetricsResult();
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.a()", 5.0);
        methods.postValue(MethodMetrics.NESTING_DEPTH, "A.a()", 1.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.a()", 30.0);
        methods.postValue(MethodMetrics.SOURCE_LINES_OF_CODE, "A.a()", 20.0);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.b()", 9.0);
        methods.postValue(MethodMetrics.NESTING_DEPTH, "A.b()", 2.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.b()", 10.0);
        methods.postValue(MethodMetrics.SOURCE_LINES_OF_CODE, "A.b()", 8.0);
        return methods;
    }

    private static List<String> columns(MetricTableModel model) {
        final List<String> columns = new ArrayList<>();
        for (int column = 0; column < model.getColumnCount(); column++) {
            columns.add(model.getColumnId(column));
        }
        return columns;
    }

    // The metrics with thresholds first, as they place the rows, and each kind by abbreviation
    public void testDefaultOrderIsByThresholdsAndAbbreviation() {
        final MetricTableModel model =
                new MetricTableModel(methods(), MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());

        assertEquals(List.of("@element", "method.nbd", "method.ncloc", "method.cc", "method.loc"), columns(model));
    }

    // Two tabs of the same profile share the layout: the second one hides and shows by the columns it has
    public void testAModelOfTheSameLayoutHidesAColumnThatAnotherModelHid() {
        final MetricTableSpecification shared = new MetricTableSpecification();
        final MetricTableModel first = new MetricTableModel(methods(), MetricLevel.METHOD, shared, selectedProfile());
        final MetricTableModel second = new MetricTableModel(methods(), MetricLevel.METHOD, shared, selectedProfile());

        first.setColumnHidden("method.cc", true);

        // The second model still has the column, and says so to the column menu
        assertTrue(columns(second).contains("method.cc"));
        assertFalse(second.isColumnHidden("method.cc"));
        second.setColumnHidden("method.cc", true);
        assertFalse(columns(second).contains("method.cc"));
        assertTrue(second.isColumnHidden("method.cc"));
        assertEquals(List.of("method.cc"), shared.getHiddenColumns());

        second.setColumnHidden("method.cc", false);
        assertTrue(columns(second).contains("method.cc"));
        assertEquals(List.of(), shared.getHiddenColumns());
    }

    public void testAModelTakesTheLayoutAnotherModelChangedAndKeepsItsOwnSort() {
        final MetricTableSpecification shared = new MetricTableSpecification();
        final MetricTableModel first = new MetricTableModel(methods(), MetricLevel.METHOD, shared, selectedProfile());
        final MetricTableModel second = new MetricTableModel(methods(), MetricLevel.METHOD, shared, selectedProfile());
        second.changeSort(columns(second).indexOf("method.loc"), false);
        first.changeSort(columns(first).indexOf("method.nbd"), true);
        assertTrue(second.usesLayout(shared));
        assertFalse(second.usesLayout(new MetricTableSpecification()));

        first.setColumnHidden("method.cc", true);
        second.layoutChangedElsewhere();

        assertEquals(List.of("@element", "method.nbd", "method.ncloc", "method.loc"), columns(second));
        assertTrue(second.isColumnHidden("method.cc"));
        assertEquals("method.loc", second.getColumnId(second.getSortColumn()));
        assertFalse(second.isAscending());

        // Its sort column hidden elsewhere, the rows go back to the default order
        first.setColumnHidden("method.loc", true);
        second.layoutChangedElsewhere();
        assertEquals(MetricTableModel.NO_SORT_COLUMN, second.getSortColumn());
    }

    public void testSavedOrderIsKeptAsItIs() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setColumnOrder(new ArrayList<>(List.of("@element", "method.cc", "method.ncloc", "method.nbd",
                "method.loc")));

        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        assertEquals(List.of("@element", "method.cc", "method.ncloc", "method.nbd", "method.loc"), columns(model));
    }

    public void testColumnsMissingFromTheSavedOrderGoLastInTheDefaultOrder() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setColumnOrder(new ArrayList<>(List.of("@element", "method.cc")));

        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        assertEquals(List.of("@element", "method.cc", "method.nbd", "method.ncloc", "method.loc"), columns(model));
    }

    public void testSortColumnIdWinsOverAStaleIndex() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setSortColumn(0);
        specification.setSortColumnId("method.nbd");

        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        assertEquals(columns(model).indexOf("method.nbd"), model.getSortColumn());
        assertTrue(model.getSortColumn() > 0);
    }

    public void testAMissingSortColumnIdFallsBackToTheDefaultOrder() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setSortColumn(3);
        specification.setSortColumnId("NoSuchMetric");
        specification.setAscending(false);

        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertTrue(model.isAscending());
        assertEquals("NoSuchMetric", specification.getSortColumnId());
    }

    public void testAMissingSortColumnIdFallsBackToTheDefaultOrderWhereverTheElementColumnIs() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setColumnOrder(new ArrayList<>(List.of("method.loc", "@element")));
        specification.setSortColumn(3);
        specification.setSortColumnId("NoSuchMetric");
        specification.setAscending(false);

        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        assertTrue(model.getElementColumn() != 0);
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertTrue(model.isAscending());
    }

    public void testAnOutOfRangeSortColumnFallsBackToTheDefaultOrderWhereverTheElementColumnIs() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setColumnOrder(new ArrayList<>(List.of("method.loc", "@element")));
        specification.setSortColumn(99);
        specification.setAscending(false);

        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        assertTrue(model.getElementColumn() != 0);
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertTrue(model.isAscending());
    }

    // U-08: with no saved sort column id (a layout never sorted) the rows are in the default order, wherever the
    // element column is
    public void testWithoutASortColumnIdFallsBackToTheDefaultOrderWhereverTheElementColumnIs() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setColumnOrder(new ArrayList<>(List.of("method.loc", "@element")));

        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        assertTrue(model.getElementColumn() != 0);
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertEquals(List.of("A.a()", "A.b()"), rows(model).subList(0, 2));
    }

    public void testChangeSortSavesTheColumnId() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        model.changeSort(3, true);

        assertEquals(3, specification.getSortColumn());
        assertEquals(columns(model).get(3), specification.getSortColumnId());
    }

    public void testColumnIdIsTheMetricIdAndTheHeaderTheAbbreviation() {
        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD,
                new MetricTableSpecification(), selectedProfile());
        final int column = columns(model).indexOf("method.cc");

        assertEquals("method.cc", model.getColumnId(column));
        assertEquals("v(G)", model.getColumnName(column));
        english(() -> assertEquals("Method", model.getColumnName(model.getElementColumn())));
        spanish(() -> assertEquals("Método", model.getColumnName(model.getElementColumn())));
    }

    // U1: a metric of the run that the profile lacks is left out instead of failing
    public void testMetricMissingFromTheProfileIsLeftOut() {
        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD,
                new MetricTableSpecification(), new MetricsProfile("empty", List.of()));

        assertEquals(List.of("@element"), columns(model));
    }

    // U4: Edit Source finds the element of a row through its measured object; there is none outside the rows
    public void testMeasuredObjectAtRowIsNullOutsideTheRows() {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult results = new MetricsResult();
        results.postValue(cc, "A.a()", 1.0);
        results.postValue(cc, "A.b()", 2.0);
        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());

        assertEquals(2, model.getRowCount());   // two methods
        for (int row = 0; row < 2; row++) {
            assertEquals(model.getValueAt(row, model.getElementColumn()), model.getMeasuredObjectAtRow(row));
        }
        assertNull(model.getMeasuredObjectAtRow(2));
    }

    // U9: a negative sort column in a damaged options file falls back to the default order
    public void testNegativeSavedSortColumnFallsBackToTheDefaultOrder() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setSortColumn(-1);

        final MetricTableModel model = new MetricTableModel(methods(), MetricLevel.METHOD, specification,
                selectedProfile());

        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
    }

    // R16: names sort naturally; a missing value comes first ascending and last descending
    public void testRowsSortNaturallyWithMissingValuesFirstWhenAscending() {
        final MetricsResult methods = new MetricsResult();
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m10()", 5.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.m10()", 1.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.m2()", 1.0);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m1()", 1.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.m1()", 1.0);
        final MetricTableModel model = new MetricTableModel(methods, MetricLevel.METHOD,
                new MetricTableSpecification(), selectedProfile());
        final int complexity = columns(model).indexOf("method.cc");

        model.changeSort(0, true);
        assertEquals(List.of("A.m1()", "A.m2()", "A.m10()"), rows(model).subList(0, 3));
        model.changeSort(complexity, true);
        assertEquals(List.of("A.m2()", "A.m1()", "A.m10()"), rows(model).subList(0, 3));
        model.changeSort(complexity, false);
        assertEquals(List.of("A.m10()", "A.m1()", "A.m2()"), rows(model).subList(0, 3));
    }

    private static MetricsResult tiedMethods() {
        final MetricsResult methods = new MetricsResult();
        for (int i = 1; i <= 12; i++) {
            methods.postValue(MethodMetrics.LINES_OF_CODE, "A.m" + i + "()", 0.0);
        }
        return methods;
    }

    // U-09: rows with the same value sort by name (naturally), also after the results are replaced, in both directions
    public void testTiedRowsSortByNameAlsoAfterRefreshing() {
        final MetricTableModel model = new MetricTableModel(tiedMethods(), MetricLevel.METHOD,
                new MetricTableSpecification(), selectedProfile());
        final int loc = columns(model).indexOf("method.loc");
        final List<String> natural = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            natural.add("A.m" + i + "()");
        }

        model.setResults(tiedMethods());
        model.changeSort(loc, true);
        assertEquals(natural, rows(model).subList(0, 12));
        model.changeSort(loc, false);
        assertEquals(natural, rows(model).subList(0, 12));
        model.setResults(tiedMethods());
        assertEquals(natural, rows(model).subList(0, 12));
    }

    // U-07: the icon of a row comes from the file of the element's pointer: the element is not restored while painting
    public void testElementIconsDoNotRestoreThePsiElement() {
        final PsiFile file = myFixture.addFileToProject("p/A.java", "package p; class A {}");
        final PsiClass aClass = ((PsiJavaFile) file).getClasses()[0];
        final MetricsResult classes = new MetricsResult() {
            @Override
            public PsiElement getElementForMeasuredObject(String measuredObject) {
                throw new AssertionError("the element was restored");
            }
        };
        classes.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "p.A", 0.5);
        classes.postValue(ClassMetrics.PERCENT_METHODS_JAVADOCED, "p.B", 0.5);
        classes.setElementForMeasuredObject("p.A", aClass);
        final MetricTableModel classModel = new MetricTableModel(classes, MetricLevel.CLASS,
                new MetricTableSpecification(), selectedProfile());
        assertEquals(JavaFileType.INSTANCE.getIcon(), classModel.getElementIcon(rowOf(classModel, "p.A")));
        assertNull(classModel.getElementIcon(rowOf(classModel, "p.B")));

        final MetricsResult packages = new MetricsResult() {
            @Override
            public PsiElement getElementForMeasuredObject(String measuredObject) {
                throw new AssertionError("the element was restored");
            }
        };
        packages.postValue(PackageMetrics.NUM_ABSTRACT_CLASSES, "p", 1.0);
        packages.postValue(PackageMetrics.NUM_ABSTRACT_CLASSES, "q", 1.0);
        packages.setElementForMeasuredObject("p", JavaPsiFacade.getInstance(getProject()).findPackage("p"));
        final MetricTableModel packageModel = new MetricTableModel(packages, MetricLevel.PACKAGE,
                new MetricTableSpecification(), selectedProfile());
        assertSame(AllIcons.Nodes.Package, packageModel.getElementIcon(rowOf(packageModel, "p")));
        assertNull(packageModel.getElementIcon(rowOf(packageModel, "q")));
    }

    // v(G) has the reference thresholds in this profile: warning 10, error 20
    private static MetricTableModel complexityModel(MetricTableSpecification specification, MetricsResult results) {
        return new MetricTableModel(results, MetricLevel.METHOD, specification, Profiles.prebuilt("complexity"));
    }

    private static MetricsResult cyclomatic(Object... elementsAndValues) {
        final MetricsResult results = new MetricsResult();
        for (int i = 0; i < elementsAndValues.length; i += 2) {
            results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, (String) elementsAndValues[i],
                    ((Number) elementsAndValues[i + 1]).doubleValue());
        }
        return results;
    }

    private static MetricsResult fourSeverities() {
        return cyclomatic("A.ok()", 4, "B.warning()", 12, "C.error()", 23, "D.worse()", 40);
    }

    public void testWithoutASavedSortTheWorstRowsGoFirst() {
        final MetricTableModel model = complexityModel(new MetricTableSpecification(), fourSeverities());

        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertEquals(List.of("D.worse()", "C.error()", "B.warning()", "A.ok()"), rows(model).subList(0, 4));
    }

    // As in the Summary: the excess of a row is that of its worst metric, whatever a warning with a small limit gives
    public void testAWarningWithASmallLimitDoesNotPutARowBeforeAWorseError() {
        final MetricInstance small = new MetricInstance(MethodMetrics.LINES_OF_CODE);
        small.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));
        final MetricsResult results = cyclomatic("A.slightly()", 21, "B.twice()", 40, "C.warning()", 12);
        results.postValue(MethodMetrics.LINES_OF_CODE, "A.slightly()", 60);
        results.postValue(MethodMetrics.LINES_OF_CODE, "C.warning()", 90);

        final MetricTableModel model = new MetricTableModel(results, MetricLevel.METHOD,
                new MetricTableSpecification(), new MetricsProfile("small limit",
                List.of(new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY), small)));

        assertEquals(List.of("B.twice()", "A.slightly()", "C.warning()"), rows(model).subList(0, 3));
    }

    // 3 over a limit of 0 is no share of it, so it does not go before a value that doubles its limit
    public void testAPlainExcessGoesAfterTheRelativeOnesOfItsSeverity() {
        final MetricInstance none = new MetricInstance(MethodMetrics.LINES_OF_CODE);
        none.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(0));
        final MetricsResult results = cyclomatic("A.some()", 1, "B.slightly()", 21, "C.warning()", 12);
        results.postValue(MethodMetrics.LINES_OF_CODE, "A.some()", 3);

        final MetricTableModel model = new MetricTableModel(results, MetricLevel.METHOD,
                new MetricTableSpecification(), new MetricsProfile("limit of 0",
                List.of(new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY), none)));

        assertEquals(List.of("B.slightly()", "A.some()", "C.warning()"), rows(model).subList(0, 3));
        assertTrue(model.isWorstFirst());
        model.changeSort(columns(model).indexOf("method.cc"), true);
        assertFalse(model.isWorstFirst());
    }

    // Without thresholds nothing is worse than anything: the header does not say so
    public void testWithoutThresholdsTheRowsAreNotWorstFirst() {
        final MetricTableModel model = new MetricTableModel(cyclomatic("A.a()", 1, "B.b()", 30), MetricLevel.METHOD,
                new MetricTableSpecification(), new MetricsProfile("no thresholds",
                List.of(new MetricInstance(MethodMetrics.LINES_OF_CODE))));
        assertFalse(model.isWorstFirst());
    }

    public void testASavedSortOnTheElementColumnIsKept() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        specification.setSortColumnId("@element");

        final MetricTableModel model = complexityModel(specification, fourSeverities());

        assertEquals(model.getElementColumn(), model.getSortColumn());
        assertEquals(List.of("A.ok()", "B.warning()", "C.error()", "D.worse()"), rows(model).subList(0, 4));
    }

    public void testSortWorstFirstForgetsTheSavedColumn() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        final MetricTableModel model = complexityModel(specification, fourSeverities());

        model.changeSort(columns(model).indexOf("method.cc"), true);
        model.sortWorstFirst();

        assertNull(specification.getSortColumnId());
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertEquals("D.worse()", rows(model).get(0));
    }

    public void testRowsOnlyInTheSnapshotGoAfterTheProblems() {
        final MetricTableModel model = complexityModel(new MetricTableSpecification(),
                cyclomatic("B.warning()", 12, "Z.ok()", 4));

        model.setSnapshotResults(cyclomatic("A.gone()", 40, "B.warning()", 12, "Z.ok()", 4));

        assertEquals(List.of("B.warning()", "A.gone()", "Z.ok()"), rows(model).subList(0, 3));
    }

    public void testWorstFirstCopesWithNaNAndInfinity() {
        final MetricTableModel model = complexityModel(new MetricTableSpecification(),
                cyclomatic("A.nan()", Double.NaN, "B.inf()", Double.POSITIVE_INFINITY, "C.error()", 23, "D.ok()", 4));

        assertEquals("B.inf()", rows(model).get(0));
        assertEquals(4, new HashSet<>(rows(model).subList(0, 4)).size());   // sorted without throwing, no row lost
    }

    public void testSortsAscendingFirst() {
        final Metric outside = TestMetric.outsideCatalog(MetricLevel.METHOD);
        final List<Metric> metrics = List.of(ClassMetrics.PERCENT_METHODS_JAVADOCED,
                MethodMetrics.CYCLOMATIC_COMPLEXITY, MethodMetrics.NUM_BRANCH_STATEMENTS, outside);
        final MetricsResult results = new MetricsResult();
        for (Metric metric : metrics) {
            results.postValue(metric, "A.a()", 1.0);
        }
        final MetricsProfile profile = new MetricsProfile("first click",
                metrics.stream().map(MetricInstance::new).toList());
        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.METHOD, new MetricTableSpecification(), profile);
        final List<String> columns = columns(model);

        assertTrue(model.sortsAscendingFirst(model.getElementColumn()));
        assertTrue(model.sortsAscendingFirst(columns.indexOf("class.javadoc-method-coverage")));
        assertFalse(model.sortsAscendingFirst(columns.indexOf("method.cc")));
        assertFalse(model.sortsAscendingFirst(columns.indexOf("method.branch-statements")));
        assertFalse(model.sortsAscendingFirst(columns.indexOf(outside.getId())));
    }

    // The rows worked out apart, as the results window does off the EDT, are those the model sorts itself
    public void testRowsWorkedOutApartAreInTheOrderOfTheModel() {
        final MetricsResult results = fourSeverities();
        final MetricsResult snapshot = cyclomatic("A.gone()", 40, "B.warning()", 12);
        final MetricsProfile profile = Profiles.prebuilt("complexity");
        final List<MetricTableModel.Sort> sorts = List.of(MetricTableModel.Sort.WORST_FIRST,
                new MetricTableModel.Sort("@element", false), new MetricTableModel.Sort("method.cc", true),
                new MetricTableModel.Sort("method.cc", false), new MetricTableModel.Sort("method.gone", false));
        for (MetricTableModel.Sort sort : sorts) {
            final MetricTableSpecification specification = new MetricTableSpecification();
            specification.setSortColumnId(sort.columnId());
            specification.setAscending(sort.ascending());
            final MetricTableModel sortedByItself = complexityModel(specification, results);
            sortedByItself.setSnapshotResults(snapshot);

            final MetricTableModel.Rows rows = MetricTableModel.rows(results, snapshot, null, null, profile, sort);
            final MetricTableModel shown = new MetricTableModel(rows, MetricLevel.METHOD, specification, profile);

            assertEquals(sort.toString(), rows(sortedByItself), rows.order());
            assertEquals(sort.toString(), rows(sortedByItself), rows(shown));
            assertEquals(sort.toString(), sortedByItself.getSortColumn(), shown.getSortColumn());
            assertTrue(shown.hasSnapshot());
        }
        // A sort by a column the results do not have is the default one
        assertEquals(MetricTableModel.Sort.WORST_FIRST, MetricTableModel.rows(results, null, null, null, profile,
                new MetricTableModel.Sort("method.gone", false)).sort());
    }

    // A click on a header while the rows were worked out: they are sorted again as it asked
    public void testRowsWorkedOutForAnotherSortAreSortedAgain() {
        final MetricTableSpecification specification = new MetricTableSpecification();
        final MetricTableModel model = complexityModel(specification, cyclomatic("A.ok()", 4));
        final MetricTableModel.Rows rows = MetricTableModel.rows(fourSeverities(), null, null, null,
                Profiles.prebuilt("complexity"), MetricTableModel.Sort.of(specification));

        assertEquals(List.of("D.worse()", "C.error()", "B.warning()", "A.ok()"), rows.order());   // worst first

        model.changeSort(model.getElementColumn(), true);
        model.show(rows, Profiles.prebuilt("complexity"));

        assertEquals(List.of("A.ok()", "B.warning()", "C.error()", "D.worse()"), rows(model));
        assertEquals(model.getElementColumn(), model.getSortColumn());
        assertTrue(model.isAscending());
    }

    // MTR-140: sorting and filtering a large table off the EDT

    // Works out the rows of a model when the test says so, off the EDT, and keeps each request
    static final class ManualWorker implements MetricTableModel.RowsWorker {
        final List<Job> jobs = new ArrayList<>();
        int workingChanges = 0;

        @Override
        public @NotNull CancellablePromise<?> submit(@NotNull Callable<@NotNull Runnable> work,
                                                     @NotNull Consumer<@NotNull Throwable> failed) {
            final Job job = new Job(work, failed, new AsyncPromise<>());
            jobs.add(job);
            return job.promise();
        }

        Job last() {
            return jobs.get(jobs.size() - 1);
        }
    }

    record Job(Callable<Runnable> work, Consumer<Throwable> failed, AsyncPromise<Object> promise) {
        // Works the rows out off the EDT and gives them to the model in it, whether it still waits for them or not
        void finish() {
            final List<Runnable> show = new ArrayList<>();
            ResultsUpdates.offTheEdt(() -> show.add(work.call()));
            show.get(0).run();
        }
    }

    private static MetricTableModel largeModel(MetricTableSpecification specification, ManualWorker worker) {
        return largeModel(specification, worker, MetricsDisplayTestCase.largeMethodRun().getResults(MetricLevel.METHOD));
    }

    private static MetricTableModel largeModel(MetricTableSpecification specification, ManualWorker worker,
                                               MetricsResult results) {
        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.METHOD, specification, selectedProfile());
        model.workOffEdt(worker, () -> worker.workingChanges++);
        return model;
    }

    // The rows of the model after each table event
    private static List<List<String>> events(MetricTableModel model) {
        final List<List<String>> events = new ArrayList<>();
        model.addTableModelListener(event -> events.add(model.rowsNow()));
        return events;
    }

    // Every sort and name filter gives off the EDT the rows a model without a worker gives at once, in the EDT
    public void testRowsWorkedOutOffTheEdtAreThoseWorkedOutAtOnce() {
        final ManualWorker worker = new ManualWorker();
        final MetricTableModel offEdt = largeModel(new MetricTableSpecification(), worker);
        final MetricTableModel atOnce = new MetricTableModel(MetricsDisplayTestCase.largeMethodRun()
                .getResults(MetricLevel.METHOD), MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());
        assertTrue(offEdt.worksOffEdt());
        assertFalse(atOnce.worksOffEdt());
        final List<Consumer<MetricTableModel>> changes = List.of(
                model -> model.changeSort(model.getElementColumn(), true),
                model -> model.setNameFilter("parser1"),
                model -> model.changeSort(columns(model).indexOf("method.cc"), true),
                model -> model.setNameFilter("  m12 "),
                model -> model.changeSort(columns(model).indexOf("method.loc"), false),
                MetricTableModel::sortWorstFirst,
                model -> model.setNameFilter("zzz"),
                model -> model.changeSort(model.getElementColumn(), false),
                model -> model.setNameFilter(""));
        for (Consumer<MetricTableModel> change : changes) {
            final List<String> before = offEdt.rowsNow();
            change.accept(atOnce);
            change.accept(offEdt);

            assertTrue(offEdt.isWorkingOutRows());
            assertEquals(before, offEdt.rowsNow());
            assertEquals(atOnce.getSortColumn(), offEdt.getSortColumn());
            assertEquals(atOnce.isAscending(), offEdt.isAscending());
            worker.last().finish();
            assertFalse(offEdt.isWorkingOutRows());
            assertEquals(atOnce.rowsNow(), offEdt.rowsNow());
        }
        assertEquals(changes.size(), worker.jobs.size());
        assertEquals(2 * changes.size(), worker.workingChanges);   // it started and stopped waiting for each one
    }

    // A newer sort or filter replaces the one in course, whose rows are never shown, even if they come
    public void testANewerRequestReplacesTheOneInCourse() {
        final ManualWorker worker = new ManualWorker();
        final MetricTableModel model = largeModel(new MetricTableSpecification(), worker);
        final List<String> before = model.rowsNow();
        final List<List<String>> events = events(model);

        model.changeSort(model.getElementColumn(), true);
        final Job byName = worker.last();
        model.setNameFilter("writer");

        assertTrue(byName.promise().isCancelled());
        assertEquals(1, worker.workingChanges);   // it waits all along
        byName.finish();
        assertEquals(before, model.rowsNow());
        assertTrue(events.isEmpty());
        assertTrue(model.isWorkingOutRows());

        worker.last().finish();

        final List<String> expected = before.stream().filter(NameFilter.of("writer"))
                .sorted(StringUtil::naturalCompare).toList();
        assertEquals(expected, model.rowsNow());
        assertEquals(List.of(expected), events);
        assertEquals(2, worker.workingChanges);
    }

    // New results, or a sort by another column given in the EDT, drop the rows being worked out off it
    public void testRowsGivenInTheEdtDropTheOnesWorkedOutOffIt() {
        final ManualWorker worker = new ManualWorker();
        final MetricTableSpecification specification = new MetricTableSpecification();
        final MetricTableModel model = largeModel(specification, worker);
        final List<String> worstFirst = model.rowsNow();
        model.changeSort(columns(model).indexOf("method.cc"), false);
        final Job byComplexity = worker.last();

        // Hiding the column it sorts by goes back to worst first, at once
        model.setColumnHidden("method.cc", true);

        assertFalse(model.isWorkingOutRows());
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        assertEquals(worstFirst, model.rowsNow());
        byComplexity.finish();
        assertEquals(worstFirst, model.rowsNow());

        model.setNameFilter("parse");
        final Job filter = worker.last();
        model.setResults(cyclomatic("A.ok()", 4, "B.parse()", 30));

        assertFalse(model.isWorkingOutRows());
        assertEquals(List.of("B.parse()"), model.rowsNow());   // the filter asked for, at once with so few rows
        filter.finish();
        assertEquals(List.of("B.parse()"), model.rowsNow());
    }

    // MTR-179: rows that could not be worked out off the EDT, a bug, are worked out in it instead, so that they are
    // those of the filter and the sort asked for; the table waits no more
    public void testRowsThatFailAreWorkedOutInTheEdt() {
        final ManualWorker worker = new ManualWorker();
        final MetricTableModel model = largeModel(new MetricTableSpecification(), worker);
        final List<String> every = model.rowsNow();
        final List<List<String>> events = events(model);

        model.changeSort(model.getElementColumn(), true);
        model.setNameFilter("parser");
        worker.last().failed().accept(new IllegalStateException("A bug"));

        assertFalse(model.isWorkingOutRows());
        final List<String> expected = every.stream().filter(NameFilter.of("parser"))
                .sorted(StringUtil::naturalCompare).toList();
        assertEquals(expected, model.rowsNow());
        assertEquals(List.of(expected), events);
        assertEquals(model.getElementColumn(), model.getSortColumn());
        assertEquals(2, worker.workingChanges);
        model.setNameFilter("parser");   // nothing left to do
        assertEquals(2, worker.jobs.size());
    }

    // MTR-179: rows cancelled elsewhere, as when the view or the project closes, leave the rows of before; the same
    // text asked for again works them out again
    public void testRowsCancelledElsewhereAreWorkedOutAgainForTheSameText() {
        final ManualWorker worker = new ManualWorker();
        final MetricTableModel model = largeModel(new MetricTableSpecification(), worker);
        final List<String> before = model.rowsNow();

        model.setNameFilter("parser");
        worker.last().failed().accept(new CancellationException());

        assertFalse(model.isWorkingOutRows());
        assertEquals(before, model.rowsNow());
        model.setNameFilter(" parser ");
        assertTrue(model.isWorkingOutRows());
        assertEquals(2, worker.jobs.size());
        worker.last().finish();
        assertEquals(before.stream().filter(NameFilter.of("parser")).toList(), model.rowsNow());
    }

    // The rows of an update of the large results, worked out off the EDT as the display works them out
    private static MetricTableModel.Rows rowsOffTheEdt(MetricsResult results, MetricTableModel.Sort sort,
                                                       String nameFilter) {
        final List<MetricTableModel.Rows> rows = new ArrayList<>();
        ResultsUpdates.offTheEdt(() -> rows.add(MetricTableModel.rows(results, null, null, null, selectedProfile(),
                sort).filtered(MetricLevel.METHOD, nameFilter, false)));
        return rows.get(0);
    }

    // MTR-179: an update of a large table with a name filter takes its rows already filtered off the EDT
    public void testAnUpdateOfALargeTableTakesItsRowsFilteredOffTheEdt() {
        final ManualWorker worker = new ManualWorker();
        final MetricsDisplayTestCase.EdtReads results = new MetricsDisplayTestCase.EdtReads();
        final MetricTableModel model = largeModel(new MetricTableSpecification(), worker, results);
        model.setNameFilter("parser");
        worker.last().finish();
        final List<String> filtered = model.rowsNow();
        final MetricTableModel.Rows rows = rowsOffTheEdt(results, MetricTableModel.Sort.WORST_FIRST, "parser");
        results.read.clear();

        model.show(rows, selectedProfile());

        assertEquals(Set.of(), results.read);
        assertEquals(1, worker.jobs.size());
        assertFalse(model.isWorkingOutRows());
        assertEquals(filtered, model.rowsNow());
    }

    // MTR-179: an update of a large table whose name filter and sort changed while it was worked out works the rows
    // asked for out off the EDT too, from its own rows, which it shows meanwhile; those being worked out from the
    // rows of before are dropped
    public void testAnUpdateOfALargeTableWorksOutTheRowsAskedForMeanwhileOffTheEdt() {
        final ManualWorker worker = new ManualWorker();
        final MetricsDisplayTestCase.EdtReads results = new MetricsDisplayTestCase.EdtReads();
        final MetricTableModel model = largeModel(new MetricTableSpecification(), worker, results);
        final MetricTableModel.Rows rows = rowsOffTheEdt(results, MetricTableModel.Sort.WORST_FIRST, "parser");
        model.setNameFilter("writer");
        model.changeSort(model.getElementColumn(), true);
        final Job before = worker.last();
        results.read.clear();

        model.show(rows, selectedProfile());

        assertEquals(Set.of(), results.read);
        assertTrue(before.promise().isCancelled());
        assertEquals(3, worker.jobs.size());
        assertTrue(model.isWorkingOutRows());
        assertEquals(rows.shown(), model.rowsNow());
        before.finish();   // dropped
        assertEquals(rows.shown(), model.rowsNow());
        worker.last().finish();
        assertEquals(List.of(results.getMeasuredObjects()).stream().filter(NameFilter.of("writer"))
                .sorted(StringUtil::naturalCompare).toList(), model.rowsNow());
        assertEquals(Set.of(), results.read);
    }

    // MTR-179: hiding the column a large table sorts by, Reset Layout and the same hidden in another view put its rows
    // back worst first off the EDT; meanwhile they stay as they were
    public void testALargeTableGoesBackToWorstFirstOffTheEdt() {
        final List<Consumer<MetricTableModel>> changes = List.of(
                model -> model.setColumnHidden("method.cc", true),
                MetricTableModel::resetLayout,
                MetricTableModel::layoutChangedElsewhere);
        for (int change = 0; change < changes.size(); change++) {
            final ManualWorker worker = new ManualWorker();
            final MetricsDisplayTestCase.EdtReads results = new MetricsDisplayTestCase.EdtReads();
            final MetricTableSpecification specification = new MetricTableSpecification();
            final MetricTableModel model = largeModel(specification, worker, results);
            final List<String> worstFirst = model.rowsNow();
            model.changeSort(columns(model).indexOf("method.cc"), false);
            worker.last().finish();
            final List<String> byComplexity = model.rowsNow();
            results.read.clear();

            if (change == 2) {
                specification.setHiddenColumns(List.of("method.cc"));   // by another view
            }
            changes.get(change).accept(model);

            assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
            assertTrue(model.isWorkingOutRows());
            assertEquals(byComplexity, model.rowsNow());
            assertEquals(Set.of(), results.read);
            worker.last().finish();
            assertEquals(worstFirst, model.rowsNow());
        }
    }

    // A table with fewer rows sorts and filters at once, in the EDT, even with a worker
    public void testASmallTableSortsAndFiltersAtOnce() {
        final ManualWorker worker = new ManualWorker();
        final MetricTableModel model = complexityModel(new MetricTableSpecification(), fourSeverities());
        model.workOffEdt(worker, () -> worker.workingChanges++);

        assertFalse(model.worksOffEdt());
        model.changeSort(model.getElementColumn(), true);
        model.setNameFilter("r");

        assertEquals(List.of("B.warning()", "C.error()", "D.worse()"), rows(model));
        assertTrue(worker.jobs.isEmpty());
        assertEquals(0, worker.workingChanges);
    }

    // The Summary shows an element in a table: whether the filter hides it is told by the rows shown
    public void testTheRowsShownTellWhetherTheNameFilterHidesARow() {
        final ManualWorker worker = new ManualWorker();
        final MetricTableModel model = largeModel(new MetricTableSpecification(), worker);
        final List<String> every = model.rowsNow();
        final String writer = every.stream().filter(row -> row.startsWith("Writer")).findFirst().orElseThrow();
        final String parser = every.stream().filter(row -> row.startsWith("Parser")).findFirst().orElseThrow();
        model.setNameFilter("parser");
        worker.last().finish();
        assertTrue(model.isHiddenByNameFilter(writer));
        assertFalse(model.isHiddenByNameFilter(parser));
        model.setNameFilter("");
        assertTrue(model.isHiddenByNameFilter(writer));   // until the rows of no filter are worked out
        worker.last().finish();
        assertFalse(model.isHiddenByNameFilter(writer));
        assertFalse(model.isHiddenByNameFilter("Nowhere.m()"));
    }

    // For a row the Summary shows: the filter and the sort asked for are applied at once, the rows being worked out
    // off the EDT dropped
    public void testANameFilterSetNowAppliesTheSortAndTheFilterAskedFor() {
        final ManualWorker worker = new ManualWorker();
        final MetricTableModel model = largeModel(new MetricTableSpecification(), worker);
        final List<String> every = model.rowsNow();
        model.changeSort(model.getElementColumn(), true);
        final Job byName = worker.last();
        model.setNameFilter("writer");

        model.setNameFilterNow("writer");

        assertFalse(model.isWorkingOutRows());
        assertTrue(byName.promise().isCancelled());
        final List<String> expected = every.stream().filter(NameFilter.of("writer"))
                .sorted(StringUtil::naturalCompare).toList();
        assertEquals(expected, model.rowsNow());
        worker.last().finish();   // dropped
        assertEquals(expected, model.rowsNow());

        model.changeSort(model.getElementColumn(), false);
        model.setNameFilterNow("writer");   // the same text, but the sort asked for is applied
        assertFalse(model.isWorkingOutRows());
        assertEquals(expected.reversed(), model.rowsNow());
        model.setNameFilterNow("");
        assertEquals(every.stream().sorted(StringUtil::naturalCompare).toList().reversed(), model.rowsNow());
    }

    /// Results that count how many times a total or a mean is worked out
    private static final class CountedTotals extends MetricsResult {
        int count = 0;

        CountedTotals(double... values) {
            for (int i = 0; i < values.length; i++) {
                postValue(MethodMetrics.LINES_OF_CODE, "A.m" + i + "()", values[i]);
            }
        }

        @Override
        public Double getTotalForMetric(Metric metric) {
            count++;
            return super.getTotalForMetric(metric);
        }

        @Override
        public Double getAverageForMetric(Metric metric) {
            count++;
            return super.getAverageForMetric(metric);
        }
    }

    // The footer asks for them on every paint
    public void testTheTotalAndTheAverageAreWorkedOutOnceForEachResults() {
        final CountedTotals results = new CountedTotals(10, 20);
        final MetricTableModel model = new MetricTableModel(results, MetricLevel.METHOD,
                new MetricTableSpecification(), selectedProfile());
        final int column = model.getElementColumn() == 0 ? 1 : 0;
        for (int paint = 0; paint < 3; paint++) {
            assertEquals(30.0, model.getSummaryValueAt(column, true));
            assertEquals(15.0, model.getSummaryValueAt(column, false));
        }
        assertEquals(2, results.count);

        final CountedTotals snapshot = new CountedTotals(1, 3);
        model.setSnapshotResults(snapshot);
        for (int paint = 0; paint < 3; paint++) {
            assertEquals(Pair.create(30.0, 4.0), model.getSummaryValueAt(column, true));
            assertEquals(Pair.create(15.0, 2.0), model.getSummaryValueAt(column, false));
        }
        assertEquals(2, snapshot.count);

        model.setResults(new CountedTotals(40, 60));
        assertEquals(Pair.create(100.0, 4.0), model.getSummaryValueAt(column, true));
        model.show(MetricTableModel.rows(new CountedTotals(5, 7), null, null, null, selectedProfile(),
                MetricTableModel.Sort.WORST_FIRST), selectedProfile());
        assertEquals(12.0, model.getSummaryValueAt(column, true));
        assertEquals(6.0, model.getSummaryValueAt(column, false));
    }

    private static int rowOf(MetricTableModel model, String element) {
        return rows(model).indexOf(element);
    }

    private static List<String> rows(MetricTableModel model) {
        final List<String> rows = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            rows.add((String) model.getValueAt(row, model.getElementColumn()));
        }
        return rows;
    }
}
