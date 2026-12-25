package stau.metro.testutil;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.testFramework.TestLoggerFactory;
import junit.framework.TestCase;

/// A test that does not start the platform but loads classes of the plugin that log, as the metrics do.
///
/// A class keeps in a constant the logger of the factory that is set when it is loaded, for the whole JVM, and the
/// tests that start the platform set theirs. If a plain test loaded the class first, [LoggedErrors] would get nothing
/// from it in the tests that run after, whose result would then depend on the order of the classes. So this sets the
/// same one.
public abstract class PlainTestCase extends TestCase {

    static {
        Logger.setFactory(TestLoggerFactory.class);
    }
}
