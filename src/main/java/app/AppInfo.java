package app;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/** Build metadata from the Maven-filtered {@code app/build.properties}. */
public record AppInfo(String name, String version, String bundleId) {

    public static AppInfo load() {
        Properties properties = new Properties();
        try (InputStream in = AppInfo.class.getResourceAsStream("/app/build.properties")) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new AppInfo(properties.getProperty("name", "Schedule Tracker"), properties.getProperty("version", "dev"),
                properties.getProperty("bundleId", "dev.scheduletracker.ScheduleTracker"));
    }
}
