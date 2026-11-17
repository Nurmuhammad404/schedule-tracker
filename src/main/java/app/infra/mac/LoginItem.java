package app.infra.mac;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Launch at login through a per-user LaunchAgent that runs {@code open <app bundle>} at login.
 * <p>
 * Chosen over {@code SMAppService.mainApp} (macOS 13+), which lists the app itself under Login Items
 * but needs a signed bundle and Objective-C error handling through JNA. A LaunchAgent works for any
 * build and is a plain, inspectable file. {@code AssociatedBundleIdentifiers} lets System Settings
 * attribute the background item to this app. Only available when running as the bundled .app, since
 * a development run has no stable executable to launch.
 */
public final class LoginItem {

    private final Path launchAgents;
    private final String label;
    private final Optional<Path> appBundle;

    public LoginItem(Path launchAgents, String label, Optional<Path> appBundle) {
        this.launchAgents = Objects.requireNonNull(launchAgents, "launchAgents");
        this.label = Objects.requireNonNull(label, "label");
        this.appBundle = Objects.requireNonNull(appBundle, "appBundle");
    }

    /** jpackage's launcher sets {@code jpackage.app-path} to the executable inside the bundle. */
    public static LoginItem forCurrentUser(String label) {
        Path home = Path.of(System.getProperty("user.home"));
        return new LoginItem(home.resolve("Library/LaunchAgents"), label,
                bundleOf(System.getProperty("jpackage.app-path")));
    }

    static Optional<Path> bundleOf(String executable) {
        if (executable == null || executable.isBlank()) {
            return Optional.empty();
        }
        for (Path p = Path.of(executable).toAbsolutePath(); p != null; p = p.getParent()) {
            if (p.getFileName() != null && p.getFileName().toString().endsWith(".app")) {
                return Optional.of(p);
            }
        }
        return Optional.empty();
    }

    public boolean isAvailable() {
        return appBundle.isPresent();
    }

    public boolean isEnabled() {
        return Files.exists(plistPath());
    }

    public void setEnabled(boolean enabled) throws IOException {
        if (!enabled) {
            Files.deleteIfExists(plistPath());
            return;
        }
        Path bundle = appBundle.orElseThrow(() -> new IllegalStateException("Launch at login needs the installed app"));
        Files.createDirectories(launchAgents);
        Path temp = Files.createTempFile(launchAgents, label, ".tmp");
        Files.writeString(temp, plist(bundle), StandardCharsets.UTF_8);
        Files.move(temp, plistPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }

    Path plistPath() {
        return launchAgents.resolve(label + ".plist");
    }

    String plist(Path bundle) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <dict>
                    <key>Label</key>
                    <string>%1$s</string>
                    <key>ProgramArguments</key>
                    <array>
                        <string>/usr/bin/open</string>
                        <string>%2$s</string>
                    </array>
                    <key>RunAtLoad</key>
                    <true/>
                    <key>LimitLoadToSessionType</key>
                    <string>Aqua</string>
                    <key>AssociatedBundleIdentifiers</key>
                    <array>
                        <string>%1$s</string>
                    </array>
                </dict>
                </plist>
                """.formatted(xml(label), xml(bundle.toString()));
    }

    private static String xml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
