package p.sub;

class Deep {
    int deep(int x) {
        if (x > 0) {
            if (x > 1) { if (x > 2) return 3; }
        }
        return 0;
    }
}
