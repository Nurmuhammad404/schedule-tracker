package app.infra.mac;

import app.service.Notifier;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Notification Center via {@code osascript display notification}. Chosen for reliability: it works
 * the same from a development run and from the bundled app, needs no native code, and does not require
 * Objective-C blocks (which UNUserNotificationCenter's authorization API does and JNA cannot create).
 * Trade-off: macOS attributes these notifications to Script Editor rather than to this app.
 * <p>
 * Title and message are passed as script arguments, never spliced into the script source, so task
 * titles cannot inject AppleScript.
 */
public final class MacNotifier implements Notifier {

    private static final Logger log = LoggerFactory.getLogger(MacNotifier.class);
    private static final long TIMEOUT_SECONDS = 5;

    @Override
    public void show(String title, String message) {
        try {
            Process process = new ProcessBuilder(command(title, message)).redirectErrorStream(true).start();
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                log.warn("osascript did not finish within {}s", TIMEOUT_SECONDS);
            } else if (process.exitValue() != 0) {
                log.warn("osascript failed: {}", new String(process.getInputStream().readAllBytes()).strip());
            }
        } catch (IOException e) {
            log.warn("Could not show notification", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static List<String> command(String title, String message) {
        return List.of("/usr/bin/osascript",
                "-e", "on run argv",
                "-e", "display notification (item 2 of argv) with title (item 1 of argv)",
                "-e", "end run",
                title, message);
    }

    public static boolean isAvailable() {
        return System.getProperty("os.name", "").toLowerCase().contains("mac")
                && java.nio.file.Files.isExecutable(java.nio.file.Path.of("/usr/bin/osascript"));
    }
}
