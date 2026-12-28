package c;

import java.io.*;

public class Empties {
    int state;
    Runnable field = () -> { try { io(); } catch (Exception e) { } };
    static { try { io(); } catch (Exception e) { /* c */ } }
    static void io() throws IOException { }

    Empties() { try { io(); } catch (IOException e) { } }

    void comment() {
        try { io(); } catch (IOException ignored) {
            // nothing to do
        }
    }
    void semicolons() { try { io(); } catch (IOException e) { ; ; } }
    void unnamed() { try { io(); } catch (IOException _) { } }
    void several() {
        try { io(); } catch (FileNotFoundException e) { } catch (EOFException | UTFDataFormatException e) { }
        catch (IOException e) { state++; }
    }
    void nested() { try { io(); } catch (IOException e) { try { io(); } catch (IOException f) { } finally { } } }
    void resources() { try (var r = new StringReader("")) { r.read(); } catch (IOException e) { } }
    void block() { try { io(); } catch (IOException e) { { } } }
    void emptyFinally() { try { io(); } catch (IOException e) { throw new X(e); } finally { } }
    Object anonymous() { return new Object() { void q() { try { io(); } catch (IOException e) { } } }; }

    static class Nested { void n() { try { io(); } catch (IOException e) { } } }
    interface I { void a(); default void d() { try { io(); } catch (IOException e) { } } }
}
