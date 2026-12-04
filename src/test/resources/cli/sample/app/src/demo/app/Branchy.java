package demo.app;

import demo.core.Simple;

/// One method with a cyclomatic complexity of 3: a warning in gate-profile.xml, not an error.
public class Branchy {

    public String grade(int score) {
        if (score > 90) {
            return "A";
        } else if (score > 50) {
            return "B";
        }
        return new Simple().greet("C");
    }
}
