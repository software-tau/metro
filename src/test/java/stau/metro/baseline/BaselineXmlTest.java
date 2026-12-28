package stau.metro.baseline;

import com.intellij.openapi.util.JDOMUtil;
import org.jdom.Element;
import stau.metro.testutil.PlainTestCase;

import java.util.List;

/// The XML of `.idea/stau-metro-baseline.xml`: stable, sorted and readable, and read back to the same acceptances.
public class BaselineXmlTest extends PlainTestCase {

    private static final String ORIGIN = "test";

    private static Acceptances sample() {
        return Acceptances.of(List.of(
                new Acceptance("method.nbd", "com.acme.Parser.parse(String)", 4, null),
                new Acceptance("class.tcc", "com.acme.Parser [app]", 1.0 / 3, null),
                new Acceptance("method.cc", "com.acme.Parser.parse(String)", 23, "Generated <grammar> & \"rules\""),
                new Acceptance("class.wmc", "com.acme.Parser [app]", 61, null)));
    }

    public void testTheElementIsSortedAndReadable() {
        assertEquals("""
                        <state formatVersion="1" pluginVersion="0.2.0">
                          <accepted element="com.acme.Parser [app]" metric="class.tcc" value="0.3333333333333333" />
                          <accepted element="com.acme.Parser [app]" metric="class.wmc" value="61" />
                          <accepted element="com.acme.Parser.parse(String)" metric="method.cc" value="23" \
                        reason="Generated &lt;grammar&gt; &amp; &quot;rules&quot;" />
                          <accepted element="com.acme.Parser.parse(String)" metric="method.nbd" value="4" />
                        </state>""",
                JDOMUtil.write(BaselineXml.write(Acceptances.of(sample().all(), "0.2.0"))));
    }

    // The files of before the version was written do not have it, and they stay so until a baseline is taken
    public void testTheVersionIsReadBackAlsoWhenThereIsNone() {
        for (String version : new String[]{"0.2.0", null}) {
            final Element state = BaselineXml.write(Acceptances.of(sample().all(), version));
            assertEquals(version, state.getAttributeValue("pluginVersion"));
            assertEquals(version, BaselineXml.read(state, ORIGIN).getPluginVersion());
        }
    }

    public void testTheSameAcceptancesWriteTheSameText() {
        final Acceptances reversed = Acceptances.of(sample().all().reversed());
        assertEquals(JDOMUtil.write(BaselineXml.write(sample())), JDOMUtil.write(BaselineXml.write(reversed)));
    }

    public void testWithoutAcceptancesTheStateIsEmpty() {
        final Element state = BaselineXml.write(Acceptances.NONE);
        assertTrue(JDOMUtil.isEmpty(state));
    }

    public void testWhatIsWrittenIsReadBack() {
        final Acceptances read = BaselineXml.read(BaselineXml.write(sample()), ORIGIN);
        assertEquals(sample(), read);
        assertEquals("Generated <grammar> & \"rules\"",
                read.get(new Acceptance.Key("method.cc", "com.acme.Parser.parse(String)")).reason());
    }

    public void testValuesAreWrittenToReadBackTheSameNumber() {
        assertEquals("23", BaselineXml.formatValue(23));
        assertEquals("-1", BaselineXml.formatValue(-1));
        assertEquals("0", BaselineXml.formatValue(-0.0));
        assertEquals("2.5", BaselineXml.formatValue(2.5));
        assertEquals("1.0E20", BaselineXml.formatValue(1e20));
        assertEquals("Infinity", BaselineXml.formatValue(Double.POSITIVE_INFINITY));
        for (double value : new double[]{0.1, 1.0 / 3, 2.0 / 3, 123456.789, 1e-9, 1e20, Double.POSITIVE_INFINITY}) {
            assertEquals(value, Double.parseDouble(BaselineXml.formatValue(value)));
        }
    }

    public void testEntriesThatCannotBeReadAreLeftOut() throws Exception {
        final Element state = JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="A.m()" metric="method.cc" value="25" />
                  <accepted metric="method.cc" value="25" />
                  <accepted element="A.n()" value="25" />
                  <accepted element="A.o()" metric="method.cc" value="many" />
                  <accepted element="A.p()" metric="method.cc" value="NaN" />
                  <accepted element="A.q()" metric="method.cc" />
                  <other element="A.r()" metric="method.cc" value="25" />
                </state>""");

        assertEquals(List.of(new Acceptance("method.cc", "A.m()", 25, null)),
                BaselineXml.read(state, ORIGIN).all());
    }

    // A file of a newer version is read as far as it can be: what this version knows is kept
    public void testANewerFormatIsReadAsFarAsItCanBe() throws Exception {
        final Element state = JDOMUtil.load("""
                <state formatVersion="2">
                  <accepted element="A.m()" metric="method.cc" value="25" reason="known" since="2027" />
                  <group name="parsers" />
                </state>""");

        assertEquals(List.of(new Acceptance("method.cc", "A.m()", 25, "known")), BaselineXml.read(state, ORIGIN).all());
    }

    // Metric ids that no provider offers now (Kotlin off, a newer plugin) are kept as they are
    public void testUnknownMetricsAreKept() throws Exception {
        final Element state = JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="A" metric="class.future-metric" value="7" />
                </state>""");

        assertEquals("""
                        <state formatVersion="1">
                          <accepted element="A" metric="class.future-metric" value="7" />
                        </state>""",
                JDOMUtil.write(BaselineXml.write(BaselineXml.read(state, ORIGIN))));
    }

    // One such character would keep the platform from saving the file, with everything accepted since then
    public void testATextWithCharactersThatXmlDoesNotAllowIsWritten() {
        final Acceptance pasted = new Acceptance("method.cc", "p.KKt.a\u0001b()", 23,
                "\u000BGenerated\u000Bgrammar \uD83D\uDE00");
        assertEquals("Generated grammar \uD83D\uDE00", pasted.reason());
        assertNull("nothing is left", new Acceptance("method.cc", "A.m()", 23, "\u0001 ").reason());

        final Acceptances acceptances = Acceptances.of(List.of(pasted));
        final Element state = BaselineXml.write(acceptances);
        assertEquals(acceptances, BaselineXml.read(state, ORIGIN));
        assertTrue(JDOMUtil.write(state).contains("p.KKt.a\uFFFDb()"));
    }
}
