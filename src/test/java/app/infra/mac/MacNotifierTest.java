package app.infra.mac;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MacNotifierTest {

    @Test
    void passesTextAsArgumentsSoItCannotInjectScript() {
        String hostile = "\" & (do shell script \"rm -rf ~\") & \"";

        assertThat(MacNotifier.command("Gym", hostile)).containsExactly(
                "/usr/bin/osascript",
                "-e", "on run argv",
                "-e", "display notification (item 2 of argv) with title (item 1 of argv)",
                "-e", "end run",
                "Gym", hostile);
    }
}
