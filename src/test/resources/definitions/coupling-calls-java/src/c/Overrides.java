package c;

interface Root {
    void r();
}

interface Left extends Root {
    void r();
}

interface Right extends Root {
    void r();
}

class Both implements Left, Right {
    public void r() {
    }
}

class Below extends Both {
    public void r() {
        super.r();
        Runnable z = super::r;
    }
}

class OverridesUser {
    void m(Root x, Left l, Right r, Both b, Below c) {
        x.r();
        l.r();
        l.r();
        r.r();
        b.r();
        c.r();
        Runnable z = x::r;
    }
}
