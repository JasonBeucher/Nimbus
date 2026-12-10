import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The Steam Controller (2026 model, through its USB "Puck" receiver) as a standard Android gamepad.
 *
 * Without Steam the controller stays in "lizard mode": the phone only sees a keyboard and a mouse (A = Enter,
 * B = Escape, D-pad = arrows; X, Y, bumpers and sticks send nothing). This daemon does what SDL's driver does
 * (SDL_hidapi_steam_triton.c): it reads the controller's own reports on the puck's controller interfaces (2 to 5,
 * one per paired controller), turns lizard mode off and keeps it off (the controller turns it back on by itself
 * after a few seconds of silence), and replays each controller as a virtual HID gamepad through /dev/uhid.
 *
 * The virtual gamepad takes scrcpy's descriptor and identity (an Xbox 360 pad, 045e:028e): Android then applies its
 * Xbox key layout (right stick on Z/RZ, triggers on LTRIGGER/RTRIGGER) and RetroArch its Xbox 360 profile.
 * Two buttons differ from a plain gamepad: Steam goes back to the home screen from any app (an injected HOME key,
 * as the shell may inject keys), and "…" (quick access) is the pad's guide button, RetroArch's in-game menu.
 *
 * On 127.0.0.1:47808 it takes "pad" or "desktop" (the launcher's control centre): desktop gives the controllers
 * back their own keyboard and mouse, pad takes them again. It starts in pad mode. It also takes "stop <package>"
 * from the Console, to force-stop an emulator before a launch (only those, see EMULATORS), and "playing <package>",
 * whether that emulator still holds a game, so the Console resumes it instead of starting it over.
 *
 * It runs as the adb shell user (app_process), which may open USB devices (MANAGE_USB) and /dev/uhid (group uhid):
 * started by install.sh, to start again after each restart of the phone.
 */
public final class SteamPad {
    private static final int VALVE = 0x28de;
    private static final int PROTEUS_PUCK = 0x1304, NEREID_PUCK = 0x1305;

    // Controller reports (first byte), see SDL's controller_structs.h
    private static final int STATE = 0x42, STATE_BLE = 0x45, STATE_TIMESTAMP = 0x47;
    private static final int WIRELESS = 0x79, WIRELESS_X = 0x46;
    private static final int WIRELESS_DISCONNECT = 1;

    // Controller buttons (TritonButtons in SDL)
    private static final int T_A = 0x1, T_B = 0x2, T_X = 0x4, T_Y = 0x8, T_QAM = 0x10, T_R3 = 0x20, T_VIEW = 0x40, T_R = 0x200,
            T_DOWN = 0x400, T_RIGHT = 0x800, T_LEFT = 0x1000, T_UP = 0x2000, T_MENU = 0x4000, T_L3 = 0x8000,
            T_STEAM = 0x10000, T_L = 0x80000, T_RIGHT_PAD_TOUCH = 0x200000, T_LEFT_PAD_TOUCH = 0x2000000;

    /**
     * scrcpy's gamepad descriptor (app/src/hid/hid_gamepad.c, Apache 2.0): 4 stick axes, 2 triggers, 16 buttons, hat;
     * plus two axes (Slider, Dial) for the trackpads as an absolute pointer: Android, whose Xbox layout does not
     * name them, gives them generic axes (AXIS_GENERIC_1 and 2), which Dolphin maps to the Wii Remote's pointer.
     */
    private static final byte[] DESCRIPTOR = bytes(
            0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0xA1, 0x00,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x33, 0x09, 0x34, 0x09, 0x36, 0x09, 0x37,
            0x15, 0x00, 0x27, 0xFF, 0xFF, 0x00, 0x00, 0x75, 0x10, 0x95, 0x06, 0x81, 0x02,
            0x05, 0x01, 0x09, 0x32, 0x09, 0x35, 0x15, 0x00, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x02,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x95, 0x10, 0x75, 0x01, 0x81, 0x02,
            0x05, 0x01, 0x09, 0x39, 0x15, 0x01, 0x25, 0x08, 0x75, 0x04, 0x95, 0x01, 0x81, 0x42,
            0xC0, 0xC0);
    // Buttons of that descriptor, as Android's Xbox layout reads them
    private static final int G_A = 1, G_B = 1 << 1, G_X = 1 << 3, G_Y = 1 << 4, G_L1 = 1 << 6, G_R1 = 1 << 7,
            G_SELECT = 1 << 10, G_START = 1 << 11, G_MODE = 1 << 12, G_THUMBL = 1 << 13, G_THUMBR = 1 << 14;

    private static volatile boolean present;

    public static void main(String[] args) throws Exception {
        log("démarrage (uid " + Process.myUid() + ")");
        Thread control = new Thread(new Runnable() {
            @Override
            public void run() {
                control();
            }
        }, "commande");
        control.setDaemon(true);
        control.start();
        Object usb = usbService();
        boolean waiting = false;
        while (true) {
            try {
                UsbDevice puck = findPuck(usb);
                if (puck != null) {
                    waiting = false;
                    serve(usb, puck);
                } else if (!waiting) {
                    log("en attente du récepteur Steam Controller");
                    waiting = true;
                }
            } catch (Throwable t) {
                log("erreur : " + t);
            }
            Thread.sleep(2000);
        }
    }

    // ---- Mode: "pad" (a real gamepad, the default) or "desktop" (the controller's own keyboard and mouse) ----

    private static final int CONTROL_PORT = 47808;
    private static final Object MODE = new Object();
    private static volatile boolean desktop;
    private static final AtomicInteger PADS = new AtomicInteger();  // controllers replayed as gamepads right now
    private static volatile int desktopPads;                        // and how many there were when we let go

    /**
     * One line in, one line out, on 127.0.0.1:47808 (the launcher's control centre): "status", "pad" or "desktop",
     * answered with the state, "pad <n>" or "desktop <n>" (n: controllers connected).
     */
    private static void control() {
        try (ServerSocket server = new ServerSocket(CONTROL_PORT, 8, InetAddress.getByName("127.0.0.1"))) {
            while (true) {
                try (Socket s = server.accept()) {
                    s.setSoTimeout(2000);
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                    String cmd = String.valueOf(in.readLine()).trim();
                    String out;
                    if (cmd.equals("pad") || cmd.equals("desktop")) {
                        setMode(cmd.equals("desktop"));
                        out = state();
                    } else if (cmd.startsWith("stop ")) {
                        out = stop(cmd.substring(5).trim());
                    } else if (cmd.startsWith("playing ")) {
                        out = playing(cmd.substring(8).trim()) ? "yes" : "no";
                    } else if (cmd.equals("status")) {
                        out = state();
                    } else {
                        out = "erreur : status, pad, desktop ou stop <émulateur>";
                    }
                    OutputStream o = s.getOutputStream();
                    o.write((out + "\n").getBytes(StandardCharsets.UTF_8));
                    o.flush();
                } catch (Throwable t) {
                    log("commande : " + t);
                }
            }
        } catch (Throwable t) {
            log("port de commande " + CONTROL_PORT + " indisponible : " + t);
        }
    }

    /** Emulators the Console may have stopped before a launch (Dolphin ignores launches while a game lingers). */
    private static final java.util.Set<String> EMULATORS = new java.util.HashSet<>(Arrays.asList(
            "org.dolphinemu.dolphinemu", "com.retroarch", "com.retroarch.aarch64", "org.ppsspp.ppsspp",
            "org.ppsspp.ppssppgold", "com.dsemu.drastic", "come.nanodata.armsx2", "io.github.lime3ds.android",
            "org.azahar_emu.azahar"));

    /** The activity an emulator shows while a game runs (its own menus are other activities). */
    private static final java.util.Map<String, String> GAME_ACTIVITY = new java.util.HashMap<>();
    static {
        GAME_ACTIVITY.put("org.dolphinemu.dolphinemu", "org.dolphinemu.dolphinemu.activities.EmulationActivity");
        GAME_ACTIVITY.put("com.retroarch", "com.retroarch.browser.retroactivity.RetroActivityFuture");
        GAME_ACTIVITY.put("com.retroarch.aarch64", "com.retroarch.browser.retroactivity.RetroActivityFuture");
        GAME_ACTIVITY.put("org.ppsspp.ppsspp", "org.ppsspp.ppsspp.PpssppActivity");
        GAME_ACTIVITY.put("org.ppsspp.ppssppgold", "org.ppsspp.ppsspp.PpssppActivity");
        GAME_ACTIVITY.put("io.github.lime3ds.android", "org.citra.citra_emu.activities.EmulationActivity");
        GAME_ACTIVITY.put("org.azahar_emu.azahar", "org.citra.citra_emu.activities.EmulationActivity");
    }

    /**
     * "playing <package>": whether that emulator still has a task whose top is its game screen (left with Home, a game
     * waits there; quit through the emulator's menu, it does not), so the Console brings it back instead of relaunching.
     */
    private static boolean playing(String pkg) {
        if (!EMULATORS.contains(pkg)) return false;
        String game = GAME_ACTIVITY.get(pkg);
        try {
            java.lang.Process p = Runtime.getRuntime().exec(new String[]{"am", "stack", "list"});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            for (String line; (line = r.readLine()) != null; ) {
                if (!line.contains("taskId=") || !line.contains(": " + pkg + "/")) continue;
                int top = line.indexOf("topActivity=ComponentInfo{");
                if (top < 0) continue;
                String activity = line.substring(top + 26, line.indexOf('}', top));
                if (game == null || activity.equals(pkg + "/" + game)) return true;
            }
            p.waitFor();
        } catch (Exception e) {
            log("playing " + pkg + " : " + e);
        }
        return false;
    }

    /** "stop <package>": force-stops an emulator, as the shell may and an app may not. */
    private static String stop(String pkg) {
        if (!EMULATORS.contains(pkg)) return "erreur : pas un émulateur connu";
        try {
            int rc = Runtime.getRuntime().exec(new String[]{"am", "force-stop", pkg}).waitFor();
            log("arrêt de " + pkg + (rc == 0 ? "" : " (code " + rc + ")"));
            return rc == 0 ? "ok" : "erreur " + rc;
        } catch (Exception e) {
            return "erreur : " + e;
        }
    }

    private static void setMode(boolean toDesktop) throws InterruptedException {
        if (desktop != toDesktop) {
            log(toDesktop ? "passage en mode clavier-souris" : "passage en mode manette");
            synchronized (MODE) {
                desktop = toDesktop;
                MODE.notifyAll();
            }
        }
        // let the switch happen, so the answer tells the new state (controllers reappear within a few reports)
        long until = System.currentTimeMillis() + 1500;
        while (System.currentTimeMillis() < until && present && (toDesktop ? PADS.get() > 0 : PADS.get() == 0)) {
            Thread.sleep(50);
        }
    }

    private static String state() {
        return desktop ? "desktop " + (present ? desktopPads : 0) : "pad " + PADS.get();
    }

    /** Opens the puck and holds or lets go of its controller interfaces as the mode says, until the puck is gone. */
    private static void serve(Object usb, UsbDevice puck) throws Exception {
        UsbDeviceConnection conn = open(usb, puck);
        log("récepteur ouvert : " + puck.getDeviceName());
        present = true;
        Grab grab = null;
        long checked = System.currentTimeMillis();
        try {
            while (true) {
                if (!desktop && grab == null) {
                    grab = new Grab(conn, puck);
                } else if (desktop && grab != null) {
                    desktopPads = PADS.get();
                    grab.release(true);
                    grab = null;
                }
                // the puck is still there? (a read cannot tell a timeout from a pulled receiver)
                if (System.currentTimeMillis() - checked >= 2000) {
                    if (findPuck(usb) == null) break;
                    checked = System.currentTimeMillis();
                }
                synchronized (MODE) {
                    MODE.wait(300);
                }
            }
            log("récepteur débranché");
        } finally {
            present = false;
            if (grab != null) grab.release(false);
            conn.close();
        }
    }

    /** The puck's controller interfaces (2 to 5, one per paired controller), taken from the kernel's HID driver. */
    private static final class Grab {
        private final UsbDeviceConnection conn;
        private final List<UsbInterface> claimed = new ArrayList<>();
        private final List<Thread> threads = new ArrayList<>();
        private final List<Slot> slots = new ArrayList<>();
        volatile boolean running = true;

        Grab(UsbDeviceConnection conn, UsbDevice puck) {
            this.conn = conn;
            for (int i = 0; i < puck.getInterfaceCount(); i++) {
                UsbInterface intf = puck.getInterface(i);
                if (intf.getId() < 2 || intf.getId() > 5 || intf.getInterfaceClass() != UsbConstants.USB_CLASS_HID) continue;
                UsbEndpoint in = null;
                for (int e = 0; e < intf.getEndpointCount(); e++) {
                    UsbEndpoint ep = intf.getEndpoint(e);
                    if (ep.getDirection() == UsbConstants.USB_DIR_IN && ep.getType() == UsbConstants.USB_ENDPOINT_XFER_INT) in = ep;
                }
                if (in == null) continue;
                if (!conn.claimInterface(intf, true)) {
                    log("interface " + intf.getId() + " : impossible de la réserver");
                    continue;
                }
                claimed.add(intf);
                Slot slot = new Slot(conn, intf.getId(), in, this);
                slots.add(slot);
                Thread t = new Thread(slot, "manette-" + (intf.getId() - 1));
                t.start();
                threads.add(t);
            }
        }

        /** Stops the gamepads; with lizard, turns the controllers' keyboard and mouse back on first. */
        void release(boolean lizard) throws InterruptedException {
            running = false;
            for (Thread t : threads) t.join(3000);
            for (Slot slot : slots) {
                if (lizard && slot.seen) lizard(conn, slot.intf, true); // an empty slot has no controller to answer
            }
            for (UsbInterface intf : claimed) conn.releaseInterface(intf); // the kernel's HID driver takes them back
        }
    }

    /** One controller interface of the puck: its reports in, a virtual gamepad out while a controller is paired. */
    private static final class Slot implements Runnable {
        private final UsbDeviceConnection conn;
        private final int intf;
        private final UsbEndpoint in;
        private final Grab grab;
        volatile boolean seen; // a controller reported on this slot

        Slot(UsbDeviceConnection conn, int intf, UsbEndpoint in, Grab grab) {
            this.conn = conn;
            this.intf = intf;
            this.in = in;
            this.grab = grab;
        }

        @Override
        public void run() {
            byte[] r = new byte[64];
            Pad pad = null;
            long kept = 0;
            try {
                while (present && grab.running) {
                    int n = conn.bulkTransfer(in, r, r.length, 250);
                    if (n <= 0) continue;
                    int id = r[0] & 0xff;
                    if ((id == STATE || id == STATE_BLE || id == STATE_TIMESTAMP) && n >= 18) {
                        if (pad == null) {
                            pad = new Pad(intf - 1);
                            PADS.incrementAndGet();
                            seen = true;
                            log("manette " + (intf - 1) + " connectée");
                            kept = 0;
                        }
                        long now = System.currentTimeMillis();
                        if (now - kept >= 3000) { // lizard mode comes back by itself when the host goes quiet
                            lizard(conn, intf, false);
                            kept = now;
                        }
                        pad.state(r, n);
                    } else if ((id == WIRELESS || id == WIRELESS_X) && n >= 2 && r[1] == WIRELESS_DISCONNECT && pad != null) {
                        log("manette " + (intf - 1) + " déconnectée");
                        pad.close();
                        pad = null;
                        PADS.decrementAndGet();
                    }
                }
            } catch (Throwable t) {
                log("manette " + (intf - 1) + " : " + t);
            } finally {
                if (pad != null) {
                    pad.close();
                    PADS.decrementAndGet();
                }
            }
        }
    }

    /** SET_REPORT (feature 1): ID_SET_SETTINGS_VALUES, SETTING_LIZARD_MODE = on or off. */
    private static void lizard(UsbDeviceConnection conn, int intf, boolean on) {
        byte[] msg = new byte[64];
        msg[0] = 1;            // report id
        msg[1] = (byte) 0x87;  // ID_SET_SETTINGS_VALUES
        msg[2] = 3;            // one ControllerSetting: number (1 byte) + value (2 bytes)
        msg[3] = 9;            // SETTING_LIZARD_MODE
        msg[4] = (byte) (on ? 1 : 0);
        int rc = conn.controlTransfer(0x21, 0x09, 0x0301, intf, msg, msg.length, 500);
        if (rc != msg.length) log("manette " + (intf - 1) + " : mode bureau non " + (on ? "rétabli" : "coupé") + " (" + rc + ")");
    }

    /** A virtual gamepad on /dev/uhid: exists while its file is open. */
    private static final class Pad {
        private final FileDescriptor fd;
        private static final int SIZE = 19; // 6 axes, 2 triggers, buttons, hat
        private final byte[] last = new byte[SIZE];
        private final byte[] next = new byte[SIZE];
        private final ByteBuffer input = ByteBuffer.allocate(6 + SIZE).order(ByteOrder.nativeOrder());
        private int pointerX = 32768, pointerY = 32768; // where the finger last was on a trackpad
        private final Thread drain;
        private volatile boolean closed;
        private boolean steam;

        Pad(int number) throws Exception {
            fd = Os.open("/dev/uhid", OsConstants.O_RDWR | OsConstants.O_CLOEXEC, 0);
            ByteBuffer b = ByteBuffer.allocate(280 + DESCRIPTOR.length).order(ByteOrder.nativeOrder());
            b.putInt(11); // UHID_CREATE2: name[128] phys[64] uniq[64] rd_size bus vendor product version country rd_data
            b.put(text("Steam Controller", 127));
            b.position(4 + 128);
            b.put(text("nimbus-steampad/" + number, 63));
            b.position(4 + 256);
            b.putShort((short) DESCRIPTOR.length);
            b.putShort((short) 0x06); // BUS_VIRTUAL
            b.putInt(0x045e);
            b.putInt(0x028e);
            b.putInt(0);
            b.putInt(0);
            b.put(DESCRIPTOR);
            Os.write(fd, b.array(), 0, b.capacity());
            Arrays.fill(last, (byte) 0xff); // the first state always goes out
            // the kernel's own messages (start, open, close): read and dropped, so its queue never fills up; with a
            // timeout, so this thread lets go of the file when the pad closes (a pending read would keep it alive)
            drain = new Thread(new Runnable() {
                @Override
                public void run() {
                    byte[] sink = new byte[4380];
                    StructPollfd p = new StructPollfd();
                    p.fd = fd;
                    p.events = (short) OsConstants.POLLIN;
                    try {
                        while (!closed) {
                            if (Os.poll(new StructPollfd[]{p}, 300) > 0 && (p.revents & OsConstants.POLLIN) != 0) {
                                Os.read(fd, sink, 0, sink.length);
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }, "uhid-" + number);
            drain.setDaemon(true);
            drain.start();
        }

        /** A controller report (TritonMTUNoQuat_t, or the 32-bit-timestamp variant, after the report id) as a gamepad report. */
        void state(byte[] r, int n) throws Exception {
            int buttons = (r[2] & 0xff) | (r[3] & 0xff) << 8 | (r[4] & 0xff) << 16 | (r[5] & 0xff) << 24;
            int lt = s16(r, 6), rt = s16(r, 8), lx = s16(r, 10), ly = s16(r, 12), rx = s16(r, 14), ry = s16(r, 16);
            // trackpads: left X/Y then pressure, right X/Y then pressure; report 0x47 has a timestamp before them
            int pads = (r[0] & 0xff) == STATE_TIMESTAMP ? 20 : 18;
            if (n >= pads + 10) {
                if ((buttons & T_RIGHT_PAD_TOUCH) != 0) {
                    pointerX = axis(s16(r, pads + 6));
                    pointerY = axis(-s16(r, pads + 8));
                } else if ((buttons & T_LEFT_PAD_TOUCH) != 0) {
                    pointerX = axis(s16(r, pads));
                    pointerY = axis(-s16(r, pads + 2));
                }
            }
            put16(next, 0, axis(lx));
            put16(next, 2, axis(-ly)); // the controller counts up as positive, HID counts down
            put16(next, 4, axis(rx));
            put16(next, 6, axis(-ry));
            put16(next, 8, pointerX);
            put16(next, 10, pointerY);
            put16(next, 12, Math.max(0, lt));
            put16(next, 14, Math.max(0, rt));
            int g = 0;
            if ((buttons & T_A) != 0) g |= G_A;
            if ((buttons & T_B) != 0) g |= G_B;
            if ((buttons & T_X) != 0) g |= G_X;
            if ((buttons & T_Y) != 0) g |= G_Y;
            if ((buttons & T_L) != 0) g |= G_L1;
            if ((buttons & T_R) != 0) g |= G_R1;
            if ((buttons & T_MENU) != 0) g |= G_SELECT; // as SDL: the "menu" bit is the left button (two squares)
            if ((buttons & T_VIEW) != 0) g |= G_START;  // and the "view" bit the right one (three lines)
            if ((buttons & T_QAM) != 0) g |= G_MODE;
            boolean steamNow = (buttons & T_STEAM) != 0;
            if (steamNow && !steam) home();
            steam = steamNow;
            if ((buttons & T_L3) != 0) g |= G_THUMBL;
            if ((buttons & T_R3) != 0) g |= G_THUMBR;
            put16(next, 16, g);
            next[18] = (byte) hat((buttons & T_UP) != 0, (buttons & T_DOWN) != 0, (buttons & T_LEFT) != 0, (buttons & T_RIGHT) != 0);
            if (Arrays.equals(next, last)) return;
            System.arraycopy(next, 0, last, 0, next.length);
            input.clear();
            input.putInt(12); // UHID_INPUT2: size, data
            input.putShort((short) next.length);
            input.put(next);
            Os.write(fd, input.array(), 0, input.position());
        }

        void close() {
            closed = true;
            try {
                Os.write(fd, new byte[]{1, 0, 0, 0}, 0, 4); // UHID_DESTROY: the gamepad goes away now
            } catch (Throwable ignored) {
            }
            try {
                drain.join(1000);
                Os.close(fd);
            } catch (Throwable ignored) {
            }
        }
    }

    /** The Steam button: the HOME key, as if pressed on the phone, so it works whatever app holds the screen. */
    private static void home() {
        try {
            Object im = Class.forName("android.hardware.input.InputManager").getMethod("getInstance").invoke(null);
            Method inject = im.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
            long now = SystemClock.uptimeMillis();
            for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                KeyEvent e = new KeyEvent(now, now, action, KeyEvent.KEYCODE_HOME, 0, 0,
                        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
                inject.invoke(im, e, 0); // INJECT_INPUT_EVENT_MODE_ASYNC
            }
        } catch (Throwable t) {
            log("bouton Steam : " + t);
        }
    }

    // ---- USB through the system's USB service, as the shell user ----

    private static Object usbService() throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "usb");
        return Class.forName("android.hardware.usb.IUsbManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
    }

    private static UsbDevice findPuck(Object usb) throws Exception {
        Bundle devices = new Bundle();
        usb.getClass().getMethod("getDeviceList", Bundle.class).invoke(usb, devices);
        devices.setClassLoader(UsbDevice.class.getClassLoader());
        for (String key : devices.keySet()) {
            UsbDevice d = devices.getParcelable(key);
            if (d != null && d.getVendorId() == VALVE && (d.getProductId() == PROTEUS_PUCK || d.getProductId() == NEREID_PUCK)) return d;
        }
        return null;
    }

    /** MANAGE_USB lets the shell grant itself the device, then the USB service opens it for us. */
    private static UsbDeviceConnection open(Object usb, UsbDevice puck) throws Exception {
        usb.getClass().getMethod("grantDevicePermission", UsbDevice.class, int.class).invoke(usb, puck, Process.myUid());
        ParcelFileDescriptor pfd = (ParcelFileDescriptor) usb.getClass()
                .getMethod("openDevice", String.class, String.class).invoke(usb, puck.getDeviceName(), "com.android.shell");
        if (pfd == null) throw new IllegalStateException("le service USB refuse d'ouvrir " + puck.getDeviceName());
        Constructor<UsbDeviceConnection> make = UsbDeviceConnection.class.getDeclaredConstructor(UsbDevice.class);
        make.setAccessible(true);
        UsbDeviceConnection conn = make.newInstance(puck);
        Method bind = UsbDeviceConnection.class.getDeclaredMethod("open", String.class, ParcelFileDescriptor.class, Context.class);
        bind.setAccessible(true);
        if (!(Boolean) bind.invoke(conn, puck.getDeviceName(), pfd, new ShellContext())) {
            throw new IllegalStateException("ouverture USB refusée");
        }
        return conn;
    }

    /** The little a UsbDeviceConnection asks of its context: the caller's target SDK. */
    private static final class ShellContext extends ContextWrapper {
        ShellContext() {
            super(null);
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public ApplicationInfo getApplicationInfo() {
            ApplicationInfo info = new ApplicationInfo();
            info.targetSdkVersion = 33;
            return info;
        }

        @Override
        public String getPackageName() {
            return "com.android.shell";
        }

        @Override
        public String getOpPackageName() {
            return "com.android.shell";
        }
    }

    // ---- Small helpers ----

    private static int s16(byte[] b, int i) {
        return (short) ((b[i] & 0xff) | (b[i + 1] & 0xff) << 8);
    }

    private static void put16(byte[] b, int i, int v) {
        b[i] = (byte) v;
        b[i + 1] = (byte) (v >> 8);
    }

    /** A signed stick value (-32768..32767) on the descriptor's 0..65535 scale. */
    private static int axis(int v) {
        return Math.max(0, Math.min(65535, 32768 + v));
    }

    /** Hat switch: 1 = up, then clockwise to 8 = up-left; 0 = centred. */
    private static int hat(boolean up, boolean down, boolean left, boolean right) {
        if (up) return left ? 8 : right ? 2 : 1;
        if (down) return left ? 6 : right ? 4 : 5;
        if (left) return 7;
        if (right) return 3;
        return 0;
    }

    private static byte[] text(String s, int max) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        return b.length <= max ? b : Arrays.copyOf(b, max);
    }

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }

    private static void log(String s) {
        System.out.println(new SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(new Date()) + " " + s);
    }
}
