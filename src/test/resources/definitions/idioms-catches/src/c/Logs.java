package c;

import org.slf4j.Logger;

public class Logs {
    static final Logger LOG = null, LOGGER = LOG, myLog = LOG;
    final Logger logger = LOG, log = LOG;
    Logger log() { return log; }
    void error(String s) { }
    static void f() { }

    void a1() { try { f(); } catch (RuntimeException e) { log.error("x", e); } }
    void a2() {
        try { f(); } catch (RuntimeException e) { LOG.warn("x"); }
        try { f(); } catch (RuntimeException e) { LOGGER.debug("x"); }
    }
    void a3() { try { f(); } catch (RuntimeException e) { this.logger.info("x"); } }
    void a4() { try { f(); } catch (RuntimeException e) { Logs.LOG.info("x"); } }
    void a5() { try { f(); } catch (RuntimeException e) { e.printStackTrace(); } }
    void a6() { try { f(); } catch (RuntimeException e) { e.printStackTrace(System.err); } }
    void a7() { try { f(); } catch (RuntimeException e) { /* why */ log.error("x"); ; } }
    void a8() { Runnable r = () -> { try { f(); } catch (RuntimeException e) { log.error("x"); } }; r.run(); }

    void n1() { try { f(); } catch (RuntimeException e) { System.err.println(e); } }
    void n2() { try { f(); } catch (RuntimeException e) { myLog.info("x"); } }
    void n3() { try { f(); } catch (RuntimeException e) { log().error("x"); } }
    void n4() { try { f(); } catch (RuntimeException e) { log.isDebugEnabled(); } }
    void n5() { try { f(); } catch (RuntimeException e) { error("x"); } }
    void n6() { try { f(); } catch (RuntimeException e) { log.error("x"); log.error("y"); } }
    void n7() { try { f(); } catch (RuntimeException e) { log.error("x"); throw e; } }
    void n8(Throwable t) { try { f(); } catch (RuntimeException e) { t.printStackTrace(); } }
}
