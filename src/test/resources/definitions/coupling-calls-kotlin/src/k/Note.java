package k;

public @interface Note {
    int n() default 0;

    String value() default "";
}
