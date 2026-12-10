import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The box service: what the home screen's Control Center needs from Android that an app may not do. It runs as the
 * shell user (started over adb, see install.sh) and lives until the phone restarts; run install.sh again after one.
 *
 * - The phone's own panel stays dark while a TV shows the phone: SurfaceFlinger powers the built-in panel down while
 *   the system stays awake, so the HDMI copy goes on (the trick scrcpy uses). It is put back dark within a moment
 *   whenever Android lights it again, and comes back when the TV is unplugged, so the phone is usable as a phone.
 * - Sleep, now or on a timer: the phone sleeps like with its power key, and the TV loses its picture. Once a sleep
 *   it asked for ends, it dismisses the lock screen: that only goes away when Smart Lock already keeps the phone
 *   unlocked; otherwise Android asks for the password as usual. Any sleep cancels the timer.
 * - The Wi-Fi network's name, which Android hides from apps without location access.
 * - The resolution Android draws at (wm size and density). In "auto", each time a TV arrives the picture is drawn at
 *   the TV's own resolution (2160 lines at most: Android goes no further than twice the panel's 1080 pixels), so a
 *   1440p screen shows 1440p and a 4K TV gets 4K, pixel for pixel; without a TV it stays as it was. The user may also
 *   force 2160, 1440 or 1080 lines (16:9), TV or not. The density follows, so everything keeps its size on screen
 *   (about 960 CSS pixels across). The choice is kept in /data/local/tmp/nimbus-res, across restarts of the service.
 * - The keyboard: LeanKeyboard, made for a remote and a controller, while a TV is plugged in (if it is installed and
 *   enabled); the phone's own keyboard again once the TV leaves (the one in use before, kept in
 *   /data/local/tmp/nimbus-ime-phone, else Samsung's). Only when the TV arrives or leaves, so a keyboard chosen by
 *   hand meanwhile stays.
 * - The TV's sound: Android keeps one media volume per output, and a screen seen for the first time (or last used
 *   without speakers) may have it at 0, so its picture comes with no sound. When a TV arrives and the media sound
 *   goes to it, a volume of 0 is put at 9 out of 15; any other volume, chosen by the user, stays.
 *
 * One line on 127.0.0.1:47807, from the home screen (fr.spookiss.nimbus.home):
 *   "status", "off", "on" (the panel), "sleep", "timer <minutes>" (0 cancels), "res <auto|2160|1440|1080>": answer
 *       "<off|on> <tv|notv> <seconds left before the timer's sleep, 0 if none> <auto|2160|1440|1080>
 *        <lines drawn, 0 if unknown> <the TV's lines, 0 without a TV>"
 *   "wifi": answers the network's name, or "-" when not connected.
 *   "stop <package>": closes that app altogether (am force-stop), for the home screen's "Fermer"; answers "stopped".
 */
public class PanelDaemon {
    static final int PORT = 47807;
    static final int MODE_OFF = 0, MODE_NORMAL = 2;

    static Class<?> surface;
    static Method setPowerMode, physicalIds;
    static Object power;
    static Method isInteractive;
    static volatile boolean wantDark = true; // what the user asked for while a TV is plugged in
    static volatile boolean tv = false;
    static volatile boolean dark = false; // what we last set
    static volatile long timerAt = 0; // System.nanoTime() at which to sleep, 0 when no timer
    // A sleep we asked for: ASKED until the phone is asleep, then ASLEEP until it wakes, when the lock screen goes.
    static final int NONE = 0, ASKED = 1, ASLEEP = 2;
    static volatile int slept = NONE;
    static volatile long askedAt = 0;

    static final String RES_FILE = "/data/local/tmp/nimbus-res";
    static volatile String resMode = "auto"; // auto, 2160, 1440 or 1080
    static volatile int tvW = 0, tvH = 0; // the TV's active mode, 0 when no TV (or not read yet)
    static volatile int drawn = 0; // lines Android draws at (the smaller side of wm size), 0 until read
    static String wanted = null; // the size and density last asked of Android ("1440x2560@427"), null: not checked yet
    static long tvReadAt = 0;

    static final String TV_IME = "org.liskovsoft.androidtv.rukeyboard/com.liskovsoft.leankeyboard.ime.LeanbackImeService";
    static final String PHONE_IME = "com.samsung.android.honeyboard/.service.HoneyBoardService";
    static final String IME_FILE = "/data/local/tmp/nimbus-ime-phone";

    static final int TV_VOLUME = 9; // out of 15: what a silent TV gets
    static long soundCheckAt = 0; // System.nanoTime() of the next look at the TV's volume, 0 when none is due
    static int soundTries = 0;

    public static void main(String[] args) throws Exception {
        surface = Class.forName("android.view.SurfaceControl");
        setPowerMode = surface.getMethod("setDisplayPowerMode", Class.forName("android.os.IBinder"), int.class);
        physicalIds = surface.getMethod("getPhysicalDisplayIds");
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                .invoke(null, "power");
        power = Class.forName("android.os.IPowerManager$Stub")
                .getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
        isInteractive = power.getClass().getMethod("isInteractive");

        ServerSocket server;
        try {
            server = new ServerSocket(PORT, 4, InetAddress.getByName("127.0.0.1"));
        } catch (java.net.BindException e) {
            System.out.println("déjà lancé");
            return;
        }
        try {
            String saved = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(RES_FILE)),
                    StandardCharsets.UTF_8).trim();
            if (saved.matches("auto|2160|1440|1080")) resMode = saved;
        } catch (Exception e) { /* never chosen: auto */ }
        Thread watch = new Thread(PanelDaemon::watch, "watch");
        watch.setDaemon(true);
        watch.start();
        System.out.println("prêt sur 127.0.0.1:" + PORT);
        while (true) {
            Socket client = server.accept();
            Thread t = new Thread(() -> serve(client), "request");
            t.setDaemon(true);
            t.start();
        }
    }

    /** One request: one line in, one line out. */
    static void serve(Socket client) {
        try (Socket c = client) {
            c.setSoTimeout(2000);
            String cmd = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8)).readLine();
            String answer;
            if ("wifi".equals(cmd)) answer = wifi();
            else if (cmd != null && cmd.matches("stop [A-Za-z][A-Za-z0-9_.]*")
                    && !cmd.equals("stop fr.spookiss.nimbus.home")) {
                run("am", "force-stop", cmd.substring(5));
                System.out.println("fermée : " + cmd.substring(5));
                answer = "stopped";
            } else {
                if ("off".equals(cmd)) { wantDark = true; apply(); }
                else if ("on".equals(cmd)) { wantDark = false; apply(); }
                else if ("sleep".equals(cmd)) sleep();
                else if (cmd != null && cmd.matches("res (auto|2160|1440|1080)")) setRes(cmd.substring(4));
                else if (cmd != null && cmd.matches("timer [0-9]{1,3}")) {
                    long min = Long.parseLong(cmd.substring(6));
                    timerAt = min > 0 ? System.nanoTime() + TimeUnit.MINUTES.toNanos(min) : 0;
                    System.out.println(min > 0 ? "veille dans " + min + " min" : "minuterie annulée");
                }
                answer = status();
            }
            OutputStream out = c.getOutputStream();
            out.write((answer + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Exception e) {
            System.out.println("requête : " + e);
        }
    }

    static String status() {
        long left = timerAt == 0 ? 0 : Math.max(1, TimeUnit.NANOSECONDS.toSeconds(timerAt - System.nanoTime()));
        return (dark ? "off" : "on") + " " + (tv ? "tv" : "notv") + " " + left + " " + resMode + " " + drawn + " "
                + (tv ? tvH : 0);
    }

    /** Every second: is a TV plugged in, is the panel as it should be, is it time to sleep, did the phone wake? */
    static void watch() {
        while (true) {
            try {
                boolean now = ((long[]) physicalIds.invoke(null)).length > 1;
                boolean arrived = now && !tv, left = !now && tv; // the first look counts: a TV there already arrives
                if (arrived) { wantDark = true; tvH = tvW = 0; } // dark by default
                tv = now;
                apply();
                resolution();
                if (arrived || left) keyboard(now);
                // The sound follows the picture a moment later: a first look after 3 s, then every 2 s for a while.
                if (arrived) { soundCheckAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(3); soundTries = 6; }
                if (left) soundCheckAt = 0;
                if (soundCheckAt != 0 && System.nanoTime() - soundCheckAt >= 0) {
                    if (tvSound() || --soundTries <= 0) soundCheckAt = 0;
                    else soundCheckAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                }

                boolean awake = (Boolean) isInteractive.invoke(power);
                if (!awake) timerAt = 0; // asleep, whatever put it there: the timer's work is done
                else if (timerAt != 0 && System.nanoTime() - timerAt >= 0) { timerAt = 0; sleep(); }

                if (slept == ASKED && !awake) slept = ASLEEP;
                else if (slept == ASKED && System.nanoTime() - askedAt > TimeUnit.SECONDS.toNanos(10)) slept = NONE;
                else if (slept == ASLEEP && awake) {
                    slept = NONE;
                    Thread.sleep(700); // the lock screen comes up with the wake-up
                    run("wm", "dismiss-keyguard");
                    System.out.println("réveil");
                }
            } catch (Exception e) {
                System.out.println("surveillance : " + e);
            }
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
    }

    /** Like the power key: the screens go dark, a key or the power button wakes the phone. */
    static void sleep() throws Exception {
        timerAt = 0;
        slept = ASKED;
        askedAt = System.nanoTime();
        System.out.println("veille");
        run("input", "keyevent", "KEYCODE_SLEEP");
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

    /** The user's choice, kept for the next start of the service, and applied now. */
    static void setRes(String mode) throws Exception {
        resMode = mode;
        java.nio.file.Files.write(java.nio.file.Paths.get(RES_FILE), mode.getBytes(StandardCharsets.UTF_8));
        System.out.println("résolution : " + mode);
        resolution();
    }

    /**
     * Draws at the resolution asked for: the TV's own in auto (nothing changes without a TV), else the lines chosen.
     * Android is only asked when the wish changes, so a size set by hand stays until the next TV or choice.
     */
    static synchronized void resolution() throws Exception {
        if (tv && tvH == 0 && System.nanoTime() - tvReadAt > TimeUnit.SECONDS.toNanos(2)) readTv();
        int w, h; // landscape
        if (!"auto".equals(resMode)) { h = Integer.parseInt(resMode); w = h * 16 / 9; }
        else if (tv && tvH > 0) {
            h = Math.min(tvH, 2160);
            w = Math.round((float) tvW * h / tvH);
        } else {
            if (drawn == 0) readDrawn();
            return;
        }
        int density = Math.round(w / 6f); // 160 dpi per 960 pixels across: the same layout at every resolution
        String wish = h + "x" + w + "@" + density; // the phone's natural orientation is portrait: lines first
        if (wish.equals(wanted)) return;
        String size = run("wm", "size"), dens = run("wm", "density");
        if (!size.contains("Override size: " + h + "x" + w)) run("wm", "size", h + "x" + w);
        if (!dens.contains("Override density: " + density)) run("wm", "density", String.valueOf(density));
        wanted = wish;
        drawn = h;
        System.out.println("dessin en " + w + "x" + h + ", densité " + density);
    }

    static final Pattern WM_SIZE = Pattern.compile("Override size: (\\d+)x(\\d+)");

    /** The lines Android draws at now, from "wm size" (the override, else the panel itself). */
    static void readDrawn() throws Exception {
        String out = run("wm", "size");
        Matcher m = WM_SIZE.matcher(out);
        if (!m.find()) {
            m = Pattern.compile("Physical size: (\\d+)x(\\d+)").matcher(out);
            if (!m.find()) return;
        }
        drawn = Math.min(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
    }

    static final Pattern EXTERNAL = Pattern.compile("^  DisplayDeviceInfo\\{.*?, (\\d+) x (\\d+), .*type EXTERNAL");

    /** The TV's active mode: SurfaceFlinger's own answer if this Android has it, else the display service's. */
    static void readTv() {
        tvReadAt = System.nanoTime();
        try {
            long[] ids = (long[]) physicalIds.invoke(null);
            Class<?> binder = Class.forName("android.os.IBinder");
            for (long id : ids) {
                Object token = surface.getMethod("getPhysicalDisplayToken", long.class).invoke(null, id);
                Object stat = surface.getMethod("getStaticDisplayInfo", binder).invoke(null, token);
                if (stat.getClass().getField("isInternal").getBoolean(stat)) continue;
                Object dyn = surface.getMethod("getDynamicDisplayInfo", binder).invoke(null, token);
                int active = dyn.getClass().getField("activeDisplayModeId").getInt(dyn);
                for (Object mode : (Object[]) dyn.getClass().getField("supportedDisplayModes").get(dyn)) {
                    if (mode.getClass().getField("id").getInt(mode) != active) continue;
                    setTv(mode.getClass().getField("width").getInt(mode), mode.getClass().getField("height").getInt(mode));
                    return;
                }
            }
        } catch (Exception e) {
            System.out.println("mode de la TV par SurfaceControl : " + e);
        }
        try {
            for (String line : run("dumpsys", "display").split("\n")) {
                Matcher m = EXTERNAL.matcher(line);
                if (m.find()) { setTv(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))); return; }
            }
        } catch (Exception e) {
            System.out.println("mode de la TV par dumpsys : " + e);
        }
    }

    static void setTv(int w, int h) {
        tvW = Math.max(w, h);
        tvH = Math.min(w, h);
        System.out.println("TV en " + tvW + "x" + tvH);
    }

    /** The TV's keyboard when a TV arrives, the phone's back when it leaves. */
    static void keyboard(boolean withTv) {
        try {
            String current = run("settings", "get", "secure", "default_input_method").trim();
            java.nio.file.Path kept = java.nio.file.Paths.get(IME_FILE);
            if (withTv) {
                if (current.equals(TV_IME)) return;
                if (!run("ime", "list", "-s").contains(TV_IME)) {
                    System.out.println("clavier TV absent ou désactivé : clavier inchangé");
                    return;
                }
                if (!current.isEmpty() && !current.equals("null")) java.nio.file.Files.write(kept, current.getBytes(StandardCharsets.UTF_8));
                run("ime", "set", TV_IME);
                System.out.println("clavier TV (LeanKeyboard), celui du téléphone gardé : " + current);
            } else {
                if (!current.equals(TV_IME)) return;
                String phone = PHONE_IME;
                try {
                    String saved = new String(java.nio.file.Files.readAllBytes(kept), StandardCharsets.UTF_8).trim();
                    if (!saved.isEmpty() && run("ime", "list", "-s").contains(saved)) phone = saved;
                } catch (Exception e) { /* none kept: Samsung's */ }
                run("ime", "set", phone);
                System.out.println("clavier du téléphone : " + phone);
            }
        } catch (Exception e) {
            System.out.println("clavier : " + e);
        }
    }

    static final Pattern HDMI_VOLUME = Pattern.compile("400 \\(hdmi\\): (\\d+)");

    /**
     * The TV's media volume, once the media sound goes to it: 0 becomes TV_VOLUME. Answers whether it could look
     * (the sound already goes to the TV); false to look again a moment later.
     */
    static boolean tvSound() {
        try {
            String audio = run("dumpsys", "audio");
            int from = audio.indexOf("- STREAM_MUSIC:");
            if (from < 0) return false;
            int to = audio.indexOf("- STREAM_", from + 1);
            String music = audio.substring(from, to < 0 ? audio.length() : to);
            Matcher devices = Pattern.compile("Devices: (.*)").matcher(music);
            if (!devices.find() || !devices.group(1).contains("hdmi")) return false; // not on the TV (yet)
            Matcher volume = HDMI_VOLUME.matcher(music);
            if (volume.find() && Integer.parseInt(volume.group(1)) == 0) {
                // Sets the volume of the output in use, the TV's; no volume panel over the picture.
                run("cmd", "media_session", "volume", "--stream", "3", "--set", String.valueOf(TV_VOLUME));
                System.out.println("son de la TV à 0 : remis à " + TV_VOLUME + "/15");
            }
            return true;
        } catch (Exception e) {
            System.out.println("son de la TV : " + e);
            return false;
        }
    }

    static final Pattern CONNECTED = Pattern.compile("connected to \"(.*)\"");

    /** The Wi-Fi network's name, read from the shell's "cmd wifi status". */
    static String wifi() throws Exception {
        Matcher m = CONNECTED.matcher(run("cmd", "wifi", "status"));
        return m.find() && !m.group(1).isEmpty() ? m.group(1) : "-";
    }

    static String run(String... command) throws Exception {
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) out.append(line).append('\n');
        }
        p.waitFor(5, TimeUnit.SECONDS);
        return out.toString();
    }
}
