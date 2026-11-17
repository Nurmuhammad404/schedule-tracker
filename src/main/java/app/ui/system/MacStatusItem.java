package app.ui.system;

import de.jangassen.jfa.ObjcToJava;
import de.jangassen.jfa.appkit.NSStatusBar;
import de.jangassen.jfa.appkit.NSStatusItem;
import de.jangassen.jfa.foundation.Foundation;
import de.jangassen.jfa.foundation.ID;
import de.jangassen.platform.mac.convert.MenuConverter;
import javafx.scene.control.Menu;

/**
 * A native NSStatusItem with a text title and a menu converted from a JavaFX {@link Menu} by NSMenuFX,
 * which keeps item texts and the item list in sync and routes clicks back to the JavaFX handlers.
 * <p>
 * Preferred over AWT's SystemTray: TrayIcon only shows images (a ticking timer would mean redrawing a
 * bitmap every second), and it would start a second GUI toolkit inside the JavaFX process. All calls
 * must happen on the FX thread, which is the AppKit main thread on macOS.
 */
final class MacStatusItem {

    /** NSVariableStatusItemLength: the item grows with its title. */
    private static final double VARIABLE_LENGTH = -1;

    private final NSStatusItem item;

    MacStatusItem(Menu menu) {
        item = NSStatusBar.systemStatusBar().statusItemWithLength(new Foundation.CGFloat(VARIABLE_LENGTH));
        Foundation.cfRetain(ObjcToJava.toID(item));
        item.setMenu(MenuConverter.convert(menu));
    }

    void setTitle(String title) {
        ID button = ObjcToJava.toID(item.button());
        Foundation.invoke(button, "setTitle:", Foundation.invoke("NSString", "stringWithUTF8String:", title));
    }

    String title() {
        ID value = Foundation.invoke(ObjcToJava.toID(item.button()), "title");
        ID utf8 = Foundation.invoke(value, "UTF8String");
        return new com.sun.jna.Pointer(utf8.longValue()).getString(0);
    }

    /** The native menu, for inspection and tests of the bridge. */
    ID nativeMenu() {
        return ObjcToJava.toID(item.menu());
    }

    void remove() {
        NSStatusBar.systemStatusBar().removeStatusItem(item);
    }
}
