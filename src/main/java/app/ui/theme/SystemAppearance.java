package app.ui.theme;

import app.service.settings.ThemePreference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The OS appearance, read and applied natively. All methods run on the FX thread. */
public interface SystemAppearance {

    Theme current();

    /** Makes native chrome (title bars, menus, dialogs) match; SYSTEM hands control back to the OS. */
    void applyNative(ThemePreference preference);

    static SystemAppearance detect() {
        Logger log = LoggerFactory.getLogger(SystemAppearance.class);
        if (System.getProperty("os.name", "").toLowerCase().contains("mac")) {
            try {
                MacSystemAppearance mac = new MacSystemAppearance();
                mac.current();
                return mac;
            } catch (Throwable e) {
                log.warn("Native appearance unavailable; following light mode", e);
            }
        }
        return new SystemAppearance() {
            @Override
            public Theme current() {
                return Theme.LIGHT;
            }

            @Override
            public void applyNative(ThemePreference preference) {
            }
        };
    }
}
