/** Doc of the module. */
module m {
    requires java.sql;
    requires transitive java.desktop;
    requires static transitive java.xml;
    exports p;
    exports p.q to other, another;
    opens p;
    uses java.lang.Runnable;
    uses p.Face;
    provides p.Face with p.One, p.q.Two;
    // exports p.r;
}
