package app.ui;

import javafx.scene.shape.SVGPath;

/** Stroke icons on a 16x16 grid; colored by the {@code .icon} style. */
public final class Icons {

    public static final String TODAY = "M8 4.5a3.5 3.5 0 1 0 0.01 0Z M8 0.75v1.75 M8 13.5v1.75 M0.75 8h1.75 M13.5 8h1.75 "
            + "M2.9 2.9l1.2 1.2 M11.9 11.9l1.2 1.2 M2.9 13.1l1.2-1.2 M11.9 4.1l1.2-1.2";
    public static final String WEEK = "M2 3.5h12v10.5h-12Z M2 6.5h12 M5 1.5v3 M11 1.5v3 M5 9.5h1 M8 9.5h1 M11 9.5h0.5";
    public static final String CATEGORIES = "M1.75 1.75h5.5l7 7-5.5 5.5-7-7Z M5 4.25a0.75 0.75 0 1 0 0.01 0Z";
    public static final String STATS = "M1.75 14.25h12.5 M4 14v-5 M8 14v-10 M12 14v-7";
    public static final String SETTINGS = "M2 4h12 M2 8h12 M2 12h12 M5 2.5v3 M10.5 6.5v3 M7 10.5v3";
    public static final String PLAY = "M5.5 3.5v9l7-4.5Z";
    public static final String STOP = "M4.5 4.5h7v7h-7Z";
    public static final String CLOCK = "M8 2a6 6 0 1 0 0.01 0Z M8 4.5v3.75l2.5 1.5";
    public static final String CHEVRON_LEFT = "M10 3l-5 5 5 5";
    public static final String CHEVRON_RIGHT = "M6 3l5 5-5 5";

    private Icons() {
    }

    public static SVGPath icon(String path) {
        SVGPath icon = new SVGPath();
        icon.setContent(path);
        icon.getStyleClass().add("icon");
        return icon;
    }
}
