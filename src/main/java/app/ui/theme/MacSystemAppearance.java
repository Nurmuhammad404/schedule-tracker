package app.ui.theme;

import app.service.settings.ThemePreference;
import com.sun.jna.Pointer;
import de.jangassen.jfa.foundation.Foundation;
import de.jangassen.jfa.foundation.ID;

/**
 * Reads {@code AppleInterfaceStyle} and sets {@code NSApp.appearance} through the Objective-C
 * runtime. JavaFX 22 exposes the color scheme via {@code Platform.getPreferences()}; on 21 this is
 * the dependable way. Must be called on the FX thread, which is the AppKit main thread on macOS and
 * has an autorelease pool for the temporary NSStrings created here.
 */
final class MacSystemAppearance implements SystemAppearance {

    @Override
    public Theme current() {
        ID defaults = Foundation.invoke("NSUserDefaults", "standardUserDefaults");
        ID style = Foundation.invoke(defaults, "stringForKey:", nsString("AppleInterfaceStyle"));
        if (Foundation.isNil(style)) {
            return Theme.LIGHT;
        }
        ID utf8 = Foundation.invoke(style, "UTF8String");
        return "Dark".equalsIgnoreCase(new Pointer(utf8.longValue()).getString(0)) ? Theme.DARK : Theme.LIGHT;
    }

    @Override
    public void applyNative(ThemePreference preference) {
        ID appearance = switch (preference) {
            case SYSTEM -> ID.NIL;
            case LIGHT -> Foundation.invoke("NSAppearance", "appearanceNamed:", nsString("NSAppearanceNameAqua"));
            case DARK -> Foundation.invoke("NSAppearance", "appearanceNamed:", nsString("NSAppearanceNameDarkAqua"));
        };
        Foundation.invoke(Foundation.invoke("NSApplication", "sharedApplication"), "setAppearance:", appearance);
    }

    private static ID nsString(String value) {
        return Foundation.invoke("NSString", "stringWithUTF8String:", value);
    }
}
