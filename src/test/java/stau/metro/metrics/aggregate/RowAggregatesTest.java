package stau.metro.metrics.aggregate;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiPackage;
import stau.metro.core.Aggregation;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.metrics.Staging;
import stau.metro.testutil.MetricTestCase;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** Which rows RowCounts and RowRatios post, and with what. */
public class RowAggregatesTest extends MetricTestCase {

    private static ResultSink recording(List<String> posts) {
        return (ResultSink) Proxy.newProxyInstance(ResultSink.class.getClassLoader(),
                new Class<?>[]{ResultSink.class}, (proxy, method, args) -> {
                    final StringBuilder post = new StringBuilder("record");
                    for (int i = 1; i < args.length; i++) {
                        post.append(' ').append(args[i] instanceof Double d ? d.intValue() : name(args[i]));
                    }
                    posts.add(post.toString());
                    return null;
                });
    }

    private static String name(Object row) {
        if (row instanceof PsiPackage p) {
            return p.getQualifiedName();
        }
        return row instanceof Project ? "project" : String.valueOf(row);
    }

    private PsiClass addClass(String source) {
        return myFixture.addClass(source);
    }

    public void testCountsPostRowsCreatedWithZeroAndIgnoreOthers() {
        final PsiClass a = addClass("package a; class A {}");
        final PsiClass b = addClass("package b; class B {}");
        final RowCounts counts =
                new RowCounts(RowsOfTest.metric(MetricLevel.PACKAGE, Aggregation.SUM, false), new Staging());
        counts.addRows(a);
        counts.addRows(b);
        counts.add(a, 2);
        final List<String> posts = new ArrayList<>();
        counts.postAll(recording(posts));
        assertSameElements(posts, List.of("record a 2", "record b 0"));
    }

    public void testOnlyTheRowsCreatedArePosted() {
        final PsiClass a = addClass("package a; class A {}");
        addClass("package b; class B {}");
        final RowCounts counts =
                new RowCounts(RowsOfTest.metric(MetricLevel.PACKAGE, Aggregation.SUM, false), new Staging());
        counts.addRows(a);
        final List<String> posts = new ArrayList<>();
        counts.postAll(recording(posts));
        assertEquals(List.of("record a 0"), posts);
    }

    public void testMaximaPostRowsCreatedWithTheHighestValueOrZero() {
        final PsiClass a = addClass("package a; class A {}");
        final PsiClass b = addClass("package b; class B {}");
        addClass("package c; class C {}");
        final RowMaxima maxima =
                new RowMaxima(RowsOfTest.metric(MetricLevel.PACKAGE, Aggregation.NONE, false), new Staging());
        maxima.addRows(a);
        maxima.addRows(b);
        maxima.offer(a, 2);
        maxima.offer(a, 5);
        maxima.offer(a, 3);
        final List<String> posts = new ArrayList<>();
        maxima.postAll(recording(posts));
        // c has no row, and b one with nothing offered
        assertSameElements(posts, List.of("record a 5", "record b 0"));
    }

    public void testMaximaProjectRowIsPostedOnlyOnceAnElementCreatesIt() {
        final RowMaxima maxima =
                new RowMaxima(RowsOfTest.metric(MetricLevel.PROJECT, Aggregation.NONE, false), new Staging());
        final List<String> posts = new ArrayList<>();
        maxima.postAll(recording(posts));
        assertEquals(List.of(), posts);
        maxima.addRows(addClass("package a; class A {}"));
        maxima.postAll(recording(posts));
        assertEquals(List.of("record project 0"), posts);
    }

    public void testRatioRowOfDenominatorOnlyIsPosted() {
        final PsiClass a = addClass("package a; class A {}");
        final PsiClass b = addClass("package b; class B {}");
        final RowRatios ratios =
                new RowRatios(RowsOfTest.metric(MetricLevel.PACKAGE, Aggregation.RATIO, false), new Staging());
        ratios.addRows(a);
        ratios.addRows(b);
        ratios.addDenominator(a, 3);
        ratios.addNumerator(b, 1);
        final List<String> posts = new ArrayList<>();
        ratios.postAll(recording(posts));
        assertSameElements(posts, List.of("record a 0 3", "record b 1 0"));
    }

    public void testRatioRowWithNoCountsPostsZeroOverZero() {
        final RowRatios ratios =
                new RowRatios(RowsOfTest.metric(MetricLevel.PROJECT, Aggregation.RATIO, false), new Staging());
        ratios.addProjectRow(getProject());
        final List<String> posts = new ArrayList<>();
        ratios.postAll(recording(posts));
        assertEquals(List.of("record project 0 0"), posts);
    }

    public void testProjectRowOnlyForProjectLevel() {
        try {
            new RowCounts(RowsOfTest.metric(MetricLevel.MODULE, Aggregation.SUM, false), new Staging())
                    .addProjectRow(getProject());
            fail();
        } catch (IllegalStateException expected) {
            // expected
        }
    }
}
