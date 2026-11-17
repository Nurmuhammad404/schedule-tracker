package app.ui;

/**
 * Spacing scale in px, on a 4px grid. JavaFX CSS looked-up values only work for paints, so sizes
 * live here and are mirrored by the {@code .gap-*} and {@code .pad-*} rules in app.css.
 */
public final class Spacing {

    public static final double XS = 4;
    public static final double S = 8;
    public static final double M = 12;
    public static final double L = 16;
    public static final double XL = 24;
    public static final double XXL = 32;

    private Spacing() {
    }
}
