import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Keeps the phone's own panel dark while it serves as a TV box. Android has no "screen off but keep drawing" for
 * apps: this runs as the shell user (started over adb, see install.sh) and asks SurfaceFlinger to power the
 * built-in panel down while the system stays awake, so the HDMI copy goes on. The trick scrcpy uses.
 *
 * - A TV plugged in: the panel goes dark, and is put back dark within a moment whenever Android lights it again
 *   (a wake-up, a notification).
 * - The TV unplugged: the panel comes back, so the phone is usable as a phone.
 * - The home screen (fr.spookiss.nimbus.home) toggles it on 127.0.0.1:47807 with one line: "off", "on" or "status";
 *   the answer is "off" or "on", then whether a TV is plugged in ("tv" or "notv").
 *
 * It lives until the phone restarts; run install.sh again after a restart.
 */
public class PanelDaemon {
    static final int PORT = 47807;
    static final int MODE_OFF = 0, MODE_NORMAL = 2;

    static Class<?> surface;
    static Method setPowerMode, physicalIds;
    static volatile boolean wantDark = true; // what the user asked for while a TV is plugged in
    static volatile boolean tv = false;
    static volatile boolean dark = false; // what we last set

    public static void main(String[] args) throws Exception {
        surface = Class.forName("android.view.SurfaceControl");
        setPowerMode = surface.getMethod("setDisplayPowerMode", Class.forName("android.os.IBinder"), int.class);
        physicalIds = surface.getMethod("getPhysicalDisplayIds");

        ServerSocket server;
        try {
            server = new ServerSocket(PORT, 4, InetAddress.getByName("127.0.0.1"));
        } catch (java.net.BindException e) {
            System.out.println("déjà lancé");
            return;
        }
        Thread watch = new Thread(PanelDaemon::watch, "watch");
        watch.setDaemon(true);
        watch.start();
        System.out.println("prêt sur 127.0.0.1:" + PORT);
        while (true) {
            try (Socket c = server.accept()) {
                c.setSoTimeout(2000);
                String cmd = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8)).readLine();
                if ("off".equals(cmd)) { wantDark = true; apply(); }
                else if ("on".equals(cmd)) { wantDark = false; apply(); }
                OutputStream out = c.getOutputStream();
                out.write(((dark ? "off" : "on") + " " + (tv ? "tv" : "notv") + "\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
            } catch (Exception e) {
                System.out.println("requête : " + e);
            }
        }
    }

    /** Every second: is a TV plugged in, and is the panel as it should be? */
    static void watch() {
        while (true) {
            try {
                boolean now = ((long[]) physicalIds.invoke(null)).length > 1;
                if (now && !tv) wantDark = true; // a TV just arrived: dark by default
                tv = now;
                apply();
            } catch (Exception e) {
                System.out.println("surveillance : " + e);
            }
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
    }

    /** Dark only while a TV shows the phone and the user wants it so; set again each time (Android may relight it). */
    static synchronized void apply() throws Exception {
        boolean shouldBeDark = tv && wantDark;
        if (!shouldBeDark && !dark) return; // nothing to undo: leave the panel to Android
        setPowerMode.invoke(null, panel(), shouldBeDark ? MODE_OFF : MODE_NORMAL);
        dark = shouldBeDark;
    }

    /** The built-in panel: Android 10 to 13 name it directly; otherwise it is the first physical display. */
    static Object panel() throws Exception {
        try {
            return surface.getMethod("getInternalDisplayToken").invoke(null);
        } catch (NoSuchMethodException e) {
            long[] ids = (long[]) physicalIds.invoke(null);
            return surface.getMethod("getPhysicalDisplayToken", long.class).invoke(null, ids[0]);
        }
    }
}
