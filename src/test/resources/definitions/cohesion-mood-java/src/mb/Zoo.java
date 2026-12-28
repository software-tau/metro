package mb;

import ma.Animal;

public class Zoo {
    protected int size;
    protected void grow() { }
    public Animal mk() {
        return new Animal() {
            int hiddenField;
            @Override public String name() { return ""; }
            void extra() { }
        };
    }
    public static class Big extends Zoo { }
}
