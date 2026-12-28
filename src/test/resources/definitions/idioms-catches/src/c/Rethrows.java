package c;

import java.io.*;
import java.util.List;

public class Rethrows {
    static void io() throws IOException { }
    static X wrap(Object o) { return new X("" + o); }
    static class Errors { static X format(Throwable e) { return new X(e); } }

    void k01() { try { io(); } catch (IOException e) { throw new X("m", e); } }
    void k02() { try { io(); } catch (IOException e) { throw wrap(e); } }
    void k03() { try { io(); } catch (IOException e) { throw new X(e.getCause() != null ? e.getCause() : e); } }
    void k04() { try { io(); } catch (IOException e) { Throwable c = e.getCause(); throw new X(c); } }
    void k05() { try { io(); } catch (IOException e) { if (e.getCause() instanceof IOException i) throw new X(i); } }
    void k06() throws IOException { try { io(); } catch (IOException e) { throw e; } }
    void k07() { try { io(); } catch (IOException e) { X x = new X("m"); x.initCause(e); throw x; } }
    void k08() { try { io(); } catch (IOException e) { throw (X) new X("m").initCause(e); } }
    void k09() { try { io(); } catch (IOException e) { throw Errors.format(e); } }
    void k10() { try { io(); } catch (IOException e) { throw new X("x" + e.getMessage(), e); } }
    void k11() { try { io(); } catch (IOException e) { try { io(); } catch (IOException f) { throw new X(e); } } }
    Object k12() {
        try { io(); return 1; } catch (IOException e) { return new Object() { void q() { throw new X("a"); } }; }
    }

    void l01() { try { io(); } catch (IOException e) { throw new X(e.getMessage()); } }
    void l02() { try { io(); } catch (IOException e) { throw new X("failed: " + e); } }
    void l03() { try { io(); } catch (IOException e) { throw new X(String.valueOf(e)); } }
    void l04() { try { io(); } catch (IOException e) { throw (RuntimeException) (new X("failed")); } }
    void l05() { try { io(); } catch (IOException e) { String m = e.getMessage(); throw new X(m); } }
    void l06() { try { io(); } catch (IOException e) { throw new X("%s".formatted(e)); } }
    void l07() { try { io(); } catch (IOException e) { List.of(1).forEach(x -> { throw new X("a"); }); } }
    void l08() { try { io(); } catch (IOException e) { Throwable a = e; Throwable b = a; throw new X(b); } }
    void l09() {
        try { io(); } catch (IOException e) {
            try { io(); } catch (IOException f) { throw new X("c"); } finally { throw new X("f"); }
        }
    }
    int l10(int i) {
        try { io(); return 0; } catch (IOException e) {
            return switch (i) {
                case 1 -> throw new X("1");
                case 2 -> throw new X("2", e);
                case 3 -> 4;
                default -> { throw new X("3"); }
            };
        }
    }
    { try { io(); } catch (IOException e) { throw new X("a"); } }
}
