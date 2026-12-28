package c;

@lombok.extern.slf4j.Slf4j
class Lomb {
    void a() { try { Logs.f(); } catch (RuntimeException e) { log.error("x", e); } }
}
