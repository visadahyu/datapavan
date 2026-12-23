import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.lang.reflect.Method;

/**
 * Holds the power key for a second and a half, as a finger does to have the power menu: run by adb's shell through
 * app_process, on the emulator alone (measure.py). Android's own `input keyevent --longpress` lets go at once, which only
 * turns the screen off; the emulator's console took no such key (run 51065094649), and Android 10 lets no shell write to an
 * input device. The key goes the way `input`'s do, by InputManager.injectInputEvent, which adb's shell may call.
 */
public final class HoldPower {
    public static void main(String[] args) throws Exception {
        Class<?> manager = Class.forName("android.hardware.input.InputManager");
        Object input = manager.getMethod("getInstance").invoke(null);
        Method inject = manager.getMethod("injectInputEvent", InputEvent.class, int.class);
        long down = SystemClock.uptimeMillis();
        System.out.println("down " + inject.invoke(input, power(down, down, KeyEvent.ACTION_DOWN), 0));
        Thread.sleep(1500);
        System.out.println("up " + inject.invoke(input, power(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP), 0));
    }

    private static KeyEvent power(long down, long at, int action) {
        return new KeyEvent(down, at, action, KeyEvent.KEYCODE_POWER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                InputDevice.SOURCE_KEYBOARD);
    }
}
