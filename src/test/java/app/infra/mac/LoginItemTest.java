package app.infra.mac;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoginItemTest {

    private static final String LABEL = "dev.scheduletracker.ScheduleTracker";

    @TempDir
    Path home;

    @Test
    void findsTheBundleFromTheJpackageExecutablePath() {
        assertThat(LoginItem.bundleOf("/Applications/Schedule Tracker.app/Contents/MacOS/Schedule Tracker"))
                .contains(Path.of("/Applications/Schedule Tracker.app"));
        assertThat(LoginItem.bundleOf("/usr/bin/java")).isEmpty();
        assertThat(LoginItem.bundleOf(null)).isEmpty();
    }

    @Test
    void enablingWritesALaunchAgentThatOpensTheBundleAndDisablingRemovesIt() throws Exception {
        Path agents = home.resolve("Library/LaunchAgents");
        LoginItem item = new LoginItem(agents, LABEL, Optional.of(Path.of("/Applications/R&D <Tools>.app")));

        assertThat(item.isAvailable()).isTrue();
        assertThat(item.isEnabled()).isFalse();

        item.setEnabled(true);

        Path plist = agents.resolve(LABEL + ".plist");
        String xml = Files.readString(plist);
        assertThat(item.isEnabled()).isTrue();
        assertThat(xml).contains("<string>/usr/bin/open</string>")
                .contains("<string>/Applications/R&amp;D &lt;Tools&gt;.app</string>")
                .contains("<key>RunAtLoad</key>\n    <true/>")
                .contains("<key>AssociatedBundleIdentifiers</key>");
        assertThat(javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(plist.toFile()).getDocumentElement().getTagName()).isEqualTo("plist");
        try (var files = Files.list(agents)) {
            assertThat(files).containsExactly(plist);
        }

        item.setEnabled(false);
        assertThat(item.isEnabled()).isFalse();
        item.setEnabled(false);
    }

    @Test
    void developmentRunsCannotEnableIt() {
        LoginItem item = new LoginItem(home, LABEL, Optional.empty());

        assertThat(item.isAvailable()).isFalse();
        assertThatThrownBy(() -> item.setEnabled(true)).isInstanceOf(IllegalStateException.class);
    }
}
