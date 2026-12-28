package c;

class SvcTest {
    void t(Root x) {
        Svc.sm();
        Svc.sm();
        new Svc(4).a();
        x.r();
        help();
    }

    static void help() {
    }
}
