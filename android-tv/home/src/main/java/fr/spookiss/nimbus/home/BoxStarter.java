package fr.spookiss.nimbus.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * Starts the box's services (panel/PanelDaemon.java and console/steampad) when they are not running, as after a restart
 * of the phone. They need the rights of adb's shell, which no app has, so the home screen speaks adb to the phone
 * itself, as a computer would, and runs panel/boot.sh (/data/local/tmp/nimbus-boot.sh) there.
 *
 * <ul>
 * <li>adb on the network port, 5555 (after "adb tcpip 5555"): there until the phone restarts. The first time, Android
 *   asks on screen whether to allow this "computer" (the home screen's own key, kept in its files); "Toujours
 *   autoriser" makes it for good, and that key then also opens the port below.</li>
 * <li>After a restart, only wireless debugging can let it in: the home screen turns it on (it may, with
 *   WRITE_SECURE_SETTINGS, granted by panel/install.sh), finds its port, connects over TLS, and asks for "tcpip:5555"
 *   so that the computer finds the phone on its usual port again; then as above.</li>
 * </ul>
 * Its log: run-as fr.spookiss.nimbus.home cat files/box-starter.log (and logcat, tag NimbusBox).
 */
final class BoxStarter {
    private static final String TAG = "NimbusBox";
    private static final int PANEL = 47807, PAD = 47808, ADB_PORT = 5555;
    private static final int A_CNXN = 0x4e584e43, A_AUTH = 0x48545541, A_OPEN = 0x4e45504f, A_OKAY = 0x59414b4f,
            A_CLSE = 0x45534c43, A_WRTE = 0x45545257, A_STLS = 0x534c5453;
    private static final int VERSION = 0x01000001, STLS_VERSION = 0x01000000, MAX_DATA = 1024 * 1024;
    private static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_RSAPUBLICKEY = 3;
    /** How long a wireless debugging port is looked for after a restart: Wi-Fi may come late. */
    private static final long PATIENCE = 180_000;

    private static final AtomicBoolean busy = new AtomicBoolean();
    private static volatile long lastLook = -1_000_000;

    private BoxStarter() { }

    /** Looks (in the background, at most every 20 s) whether the services run, and starts them if not. */
    static void ensure(Context context) {
        Context app = context.getApplicationContext();
        if (SystemClock.elapsedRealtime() - lastLook < 20_000 || !busy.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                start(app);
            } catch (Throwable e) {
                log(app, "échec : " + e);
            } finally {
                lastLook = SystemClock.elapsedRealtime();
                busy.set(false);
            }
        }, "box-starter").start();
    }

    private static void start(Context app) throws Exception {
        SharedPreferences prefs = app.getSharedPreferences("box", Context.MODE_PRIVATE);
        boolean trusted = prefs.getBoolean("trusted", false);
        boolean running = answers(PANEL) && answers(PAD);
        if (running && trusted) return;
        if (Build.VERSION.SDK_INT < 30) return; // no wireless debugging before Android 11

        KeyPair key = key(app);
        if (!trusted) log(app, "première connexion : Android va demander d'autoriser l'accueil (Toujours autoriser)");
        // Long enough for someone to answer Android's question with the remote, the first time.
        Adb adb = Adb.plain(key, trusted ? 8_000 : 120_000);
        if (adb == null && trusted) adb = afterRestart(app, key);
        if (adb == null) {
            if (!trusted) log(app, "pas de connexion adb : lancer « adb tcpip 5555 » depuis l'ordinateur, puis revenir à l'accueil");
            return;
        }
        try {
            if (!trusted) {
                prefs.edit().putBoolean("trusted", true).apply();
                log(app, "accueil autorisé par Android");
            }
            if (!(answers(PANEL) && answers(PAD))) log(app, adb.run("shell:sh /data/local/tmp/nimbus-boot.sh").trim());
        } finally {
            adb.close();
        }
    }

    /** After a restart: wireless debugging on, its port found, then back to port 5555 as "adb tcpip 5555" would. */
    private static Adb afterRestart(Context app, KeyPair key) throws Exception {
        if (app.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) {
            log(app, "services arrêtés, mais l'accueil n'a pas la permission d'allumer le débogage sans fil (panel/install.sh)");
            return null;
        }
        long end = SystemClock.elapsedRealtime() + PATIENCE;
        int misses = 0;
        while (SystemClock.elapsedRealtime() < end) {
            if (Settings.Global.getInt(app.getContentResolver(), "adb_wifi_enabled", 0) != 1) {
                Settings.Global.putInt(app.getContentResolver(), "adb_wifi_enabled", 1);
                log(app, "débogage sans fil allumé");
                SystemClock.sleep(2_000);
            }
            int port = announcedPort(app);
            if (port == 0 && ++misses == 3) {
                log(app, "port du débogage sans fil pas annoncé : recherche port par port (quelques minutes)");
                port = tlsPort();
            }
            if (port > 0) {
                try (Adb tls = Adb.tls(key, port)) {
                    log(app, "connecté au débogage sans fil (port " + port + ")");
                    tls.run("tcpip:" + ADB_PORT); // adb restarts on that port: this connection ends
                }
                for (int i = 0; i < 10; i++) {
                    SystemClock.sleep(1_500);
                    Adb adb = Adb.plain(key, 8_000);
                    if (adb != null) return adb;
                }
                log(app, "adb ne revient pas sur le port " + ADB_PORT);
                return null;
            }
            SystemClock.sleep(5_000); // Wi-Fi not there yet, or Android still starting wireless debugging
        }
        log(app, "pas de débogage sans fil (Wi-Fi absent, ou réseau pas autorisé pour le débogage sans fil)");
        return null;
    }

    /** A service of the box answering "status" on its local port. */
    private static boolean answers(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 500);
            s.setSoTimeout(2_000);
            s.getOutputStream().write("status\n".getBytes(StandardCharsets.UTF_8));
            return s.getInputStream().read() != -1;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * The port of wireless debugging as Android announces it on the network (mDNS, "_adb-tls-connect._tcp", as
     * "adb mdns services" sees it), checked on this phone itself; 0 when not heard within 15 s.
     */
    private static int announcedPort(Context app) throws InterruptedException {
        NsdManager nsd = app.getSystemService(NsdManager.class);
        LinkedBlockingQueue<NsdServiceInfo> heard = new LinkedBlockingQueue<>();
        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo service) { heard.add(service); }
            @Override public void onServiceLost(NsdServiceInfo service) { }
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onDiscoveryStopped(String type) { }
            @Override public void onStartDiscoveryFailed(String type, int error) { }
            @Override public void onStopDiscoveryFailed(String type, int error) { }
        };
        nsd.discoverServices("_adb-tls-connect._tcp", NsdManager.PROTOCOL_DNS_SD, listener);
        try {
            long end = SystemClock.elapsedRealtime() + 15_000;
            while (SystemClock.elapsedRealtime() < end) {
                NsdServiceInfo service = heard.poll(500, TimeUnit.MILLISECONDS);
                if (service == null) continue;
                int port = resolve(nsd, service); // other devices of the network announce theirs too
                if (port > 0 && speaksTls(port)) return port;
            }
            return 0;
        } finally {
            try {
                nsd.stopServiceDiscovery(listener);
            } catch (IllegalArgumentException e) { /* discovery never started */ }
        }
    }

    @SuppressWarnings("deprecation") // resolveService: its replacement needs Android 14
    private static int resolve(NsdManager nsd, NsdServiceInfo service) throws InterruptedException {
        AtomicInteger port = new AtomicInteger();
        CountDownLatch done = new CountDownLatch(1);
        nsd.resolveService(service, new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo s, int error) { done.countDown(); }
            @Override public void onServiceResolved(NsdServiceInfo s) { port.set(s.getPort()); done.countDown(); }
        });
        done.await(5, TimeUnit.SECONDS);
        return port.get();
    }

    /**
     * The port of wireless debugging when it is not announced: the one local port that answers adb's hello with a
     * request for TLS, among the 28 000 that Linux picks such ports from (slow: minutes).
     */
    private static int tlsPort() throws InterruptedException {
        final int first = 32768, last = 60999, lanes = 32; // Linux's range for such ports
        AtomicInteger found = new AtomicInteger();
        Thread[] threads = new Thread[lanes];
        for (int lane = 0; lane < lanes; lane++) {
            final int start = first + lane;
            threads[lane] = new Thread(() -> {
                for (int port = start; port <= last && found.get() == 0; port += lanes) {
                    if (port != PANEL && port != PAD && speaksTls(port)) found.compareAndSet(0, port);
                }
            }, "adb-port");
            threads[lane].start();
        }
        for (Thread t : threads) t.join();
        return found.get();
    }

    private static boolean speaksTls(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 100);
            s.setSoTimeout(1_000);
            Adb.write(s.getOutputStream(), A_CNXN, VERSION, MAX_DATA, "host::\0".getBytes(StandardCharsets.UTF_8));
            return Adb.read(new DataInputStream(s.getInputStream())).command == A_STLS;
        } catch (IOException e) {
            return false; // closed, or not adb
        }
    }

    // ---- The home screen's adb key: RSA 2048, made once, kept in the app's files ----

    private static KeyPair key(Context app) throws Exception {
        File priv = new File(app.getFilesDir(), "adbkey"), pub = new File(app.getFilesDir(), "adbkey.pub");
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        if (priv.isFile() && pub.isFile()) {
            return new KeyPair(rsa.generatePublic(new X509EncodedKeySpec(readAll(pub))),
                    rsa.generatePrivate(new PKCS8EncodedKeySpec(readAll(priv))));
        }
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair key = gen.generateKeyPair();
        try (FileOutputStream out = new FileOutputStream(priv)) { out.write(key.getPrivate().getEncoded()); }
        try (FileOutputStream out = new FileOutputStream(pub)) { out.write(key.getPublic().getEncoded()); }
        return key;
    }

    private static byte[] readAll(File f) throws IOException {
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            byte[] b = new byte[(int) f.length()];
            in.readFully(b);
            return b;
        }
    }

    /** The public key as adbd stores it (android_pubkey_encode), base64, with a name. */
    private static byte[] adbPublicKey(RSAPublicKey pub) {
        BigInteger n = pub.getModulus(), r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32)).mod(r32); // -1 / n[0] mod 2^32
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n); // (2^2048)^2 mod n
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(n0inv.intValue()).put(littleEndian(n)).put(littleEndian(rr))
                .putInt(pub.getPublicExponent().intValue());
        return (Base64.encodeToString(b.array(), Base64.NO_WRAP) + " accueil@nimbus\0").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] littleEndian(BigInteger v) {
        byte[] big = v.toByteArray(), out = new byte[256];
        for (int i = 0; i < 256 && i < big.length; i++) out[i] = big[big.length - 1 - i];
        return out;
    }

    /** adb's answer to a token: RSA PKCS#1 v1.5, the token standing for a SHA-1 digest. */
    private static byte[] sign(KeyPair key, byte[] token) throws Exception {
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(key.getPrivate());
        s.update(new byte[] { 0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14 });
        s.update(token);
        return s.sign();
    }

    /** A self-signed certificate for the key: TLS wants one, adbd only looks at the key inside. */
    private static X509Certificate certificate(KeyPair key) throws Exception {
        byte[] sha256Rsa = seq(new byte[] { 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01,
                0x01, 0x0b }, new byte[] { 0x05, 0x00 });
        byte[] name = tlv(0x30, tlv(0x31, seq(new byte[] { 0x06, 0x03, 0x55, 0x04, 0x03 },
                tlv(0x0c, "Accueil Nimbus".getBytes(StandardCharsets.UTF_8)))));
        byte[] validity = seq(tlv(0x17, "250101000000Z".getBytes(StandardCharsets.US_ASCII)),
                tlv(0x17, "491231235959Z".getBytes(StandardCharsets.US_ASCII)));
        byte[] tbs = seq(new byte[] { 0x02, 0x01, 0x01 }, sha256Rsa, name, validity, name, key.getPublic().getEncoded());
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key.getPrivate());
        s.update(tbs);
        byte[] sig = s.sign(), bits = new byte[sig.length + 1];
        System.arraycopy(sig, 0, bits, 1, sig.length);
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(seq(tbs, sha256Rsa, tlv(0x03, bits))));
    }

    private static byte[] seq(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return tlv(0x30, out.toByteArray());
    }

    private static byte[] tlv(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int n = content.length;
        if (n < 0x80) out.write(n);
        else if (n < 0x100) { out.write(0x81); out.write(n); }
        else { out.write(0x82); out.write(n >> 8); out.write(n & 0xff); }
        out.write(content, 0, n);
        return out.toByteArray();
    }

    private static void log(Context app, String line) {
        Log.i(TAG, line);
        File f = new File(app.getFilesDir(), "box-starter.log");
        if (f.length() > 64 * 1024) f.delete();
        String stamp = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE).format(new Date());
        try (FileOutputStream out = new FileOutputStream(f, true)) {
            out.write((stamp + " " + line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) { /* the log is only a help */ }
    }

    // ---- adb's protocol, as much as running one command needs ----

    private static final class Packet {
        final int command, arg0, arg1;
        final byte[] data;

        Packet(int command, int arg0, int arg1, byte[] data) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }

    private static final class Adb implements AutoCloseable {
        private final Socket socket;
        private DataInputStream in;
        private OutputStream out;

        private Adb(Socket socket, InputStream in, OutputStream out) {
            this.socket = socket;
            this.in = new DataInputStream(in);
            this.out = out;
        }

        /** Port 5555, with the key: null when the port is closed or the key not allowed (in time). */
        static Adb plain(KeyPair key, int authWait) throws Exception {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress("127.0.0.1", ADB_PORT), 1_000);
                s.setSoTimeout(5_000);
                Adb adb = new Adb(s, s.getInputStream(), s.getOutputStream());
                adb.send(A_CNXN, VERSION, MAX_DATA, "host::\0".getBytes(StandardCharsets.UTF_8));
                boolean signed = false;
                while (true) {
                    Packet p = adb.receive();
                    if (p.command == A_CNXN) {
                        s.setSoTimeout(30_000);
                        return adb;
                    }
                    if (p.command != A_AUTH || p.arg0 != AUTH_TOKEN) continue;
                    if (!signed) {
                        adb.send(A_AUTH, AUTH_SIGNATURE, 0, sign(key, p.data));
                        signed = true;
                    } else { // not allowed yet: Android asks on screen
                        adb.send(A_AUTH, AUTH_RSAPUBLICKEY, 0, adbPublicKey((RSAPublicKey) key.getPublic()));
                        s.setSoTimeout(authWait);
                    }
                }
            } catch (IOException e) { // closed port, refused, or no answer in time
                s.close();
                return null;
            }
        }

        /** The wireless debugging port: hello, TLS with the key's certificate, then adb inside it. */
        static Adb tls(KeyPair key, int port) throws Exception {
            Socket s = new Socket();
            s.connect(new InetSocketAddress("127.0.0.1", port), 1_000);
            s.setSoTimeout(10_000);
            Adb adb = new Adb(s, s.getInputStream(), s.getOutputStream());
            adb.send(A_CNXN, VERSION, MAX_DATA, "host::\0".getBytes(StandardCharsets.UTF_8));
            if (adb.receive().command != A_STLS) throw new IOException("pas de TLS sur " + port);
            adb.send(A_STLS, STLS_VERSION, 0, new byte[0]);

            // Always this key: adbd lists the keys it knows as "certificate authorities", which a standard key
            // manager would match against the certificate's issuer, and then send none.
            X509Certificate[] chain = { certificate(key) };
            KeyManager[] ourKey = { new X509ExtendedKeyManager() {
                @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket socket) { return "adb"; }
                @Override public String chooseEngineClientAlias(String[] types, Principal[] issuers, SSLEngine engine) { return "adb"; }
                @Override public String[] getClientAliases(String type, Principal[] issuers) { return new String[] { "adb" }; }
                @Override public X509Certificate[] getCertificateChain(String alias) { return chain; }
                @Override public PrivateKey getPrivateKey(String alias) { return key.getPrivate(); }
                @Override public String[] getServerAliases(String type, Principal[] issuers) { return null; }
                @Override public String chooseServerAlias(String type, Principal[] issuers, Socket socket) { return null; }
            } };
            TrustManager[] anyServer = { new X509TrustManager() { // adbd's certificate is its own, self-signed
                @Override public void checkClientTrusted(X509Certificate[] c, String type) { }
                @Override public void checkServerTrusted(X509Certificate[] c, String type) { }
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            } };
            SSLContext tls = SSLContext.getInstance("TLSv1.3");
            tls.init(ourKey, anyServer, null);
            SSLSocket ssl = (SSLSocket) tls.getSocketFactory().createSocket(s, "127.0.0.1", port, true);
            ssl.setUseClientMode(true);
            ssl.startHandshake();
            adb.in = new DataInputStream(ssl.getInputStream());
            adb.out = ssl.getOutputStream();
            while (adb.receive().command != A_CNXN) { /* adbd says hello again, inside TLS */ }
            s.setSoTimeout(30_000);
            return adb;
        }

        /** Runs an adb service ("shell:…", "tcpip:5555") and returns what it wrote, until it ends. */
        String run(String service) throws IOException {
            int local = 1;
            send(A_OPEN, local, 0, (service + "\0").getBytes(StandardCharsets.UTF_8));
            StringBuilder text = new StringBuilder();
            try {
                while (true) {
                    Packet p = receive();
                    if (p.command == A_WRTE) {
                        text.append(new String(p.data, StandardCharsets.UTF_8));
                        send(A_OKAY, local, p.arg0, new byte[0]);
                    } else if (p.command == A_CLSE) {
                        send(A_CLSE, local, p.arg0, new byte[0]);
                        return text.toString();
                    }
                }
            } catch (EOFException | SocketTimeoutException e) {
                return text.toString(); // adb went away (tcpip restarts it), or the command keeps quiet
            } catch (IOException e) {
                if (service.startsWith("tcpip:")) return text.toString();
                throw e;
            }
        }

        private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
            write(out, command, arg0, arg1, data);
        }

        private Packet receive() throws IOException {
            return read(in);
        }

        static void write(OutputStream out, int command, int arg0, int arg1, byte[] data) throws IOException {
            int sum = 0;
            for (byte b : data) sum += b & 0xff;
            ByteBuffer h = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
            h.putInt(command).putInt(arg0).putInt(arg1).putInt(data.length).putInt(sum).putInt(~command).put(data);
            out.write(h.array());
            out.flush();
        }

        static Packet read(DataInputStream in) throws IOException {
            byte[] head = new byte[24];
            in.readFully(head);
            ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
            int command = h.getInt(), arg0 = h.getInt(), arg1 = h.getInt(), length = h.getInt();
            if (length < 0 || length > MAX_DATA) throw new IOException("paquet adb illisible");
            byte[] data = new byte[length];
            in.readFully(data);
            return new Packet(command, arg0, arg1, data);
        }

        @Override
        public void close() {
            try {
                socket.close();
            } catch (IOException e) { /* already gone */ }
        }
    }
}
