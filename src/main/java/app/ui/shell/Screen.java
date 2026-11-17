package app.ui.shell;

import app.ui.Icons;

public enum Screen {
    TODAY("Today", Icons.TODAY),
    WEEK("Week", Icons.WEEK),
    CATEGORIES("Categories", Icons.CATEGORIES),
    STATS("Stats", Icons.STATS),
    SETTINGS("Settings", Icons.SETTINGS);

    private final String title;
    private final String icon;

    Screen(String title, String icon) {
        this.title = title;
        this.icon = icon;
    }

    public String title() {
        return title;
    }

    public String icon() {
        return icon;
    }
}
