package p;

/**
 * Several elements on one line.

 * TODO in the Javadoc
 */
class Border { // after the brace
    int a; int b; /* one */ /* two */

    int one() { return 1; } int two() { return 2; } // after two

    /** Doc. */
    int three(int x, // the parameter
              int y) {
        /* three

           lines */ /* and another on the last */
        String s = "// no comment";
        return x /* a */ + y /* b */; // c
        // TODO at the end
    }

    static class Nested { int n; /* nested */ } // of Nested

    interface Shape {
        /** One. */ double area(/** Two. */ int scale);
        /// Markdown.
        /// FIXME in Markdown
        double side();
    }
}
