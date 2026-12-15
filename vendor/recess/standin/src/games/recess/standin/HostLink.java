package games.recess.standin;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.util.Log;
import android.view.Display;
import android.view.WindowManagerGlobal;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Semaphore;

/**
 * What Recess, on the host, asks of Android: a TCP server on the container's network, one JSON
 * object a line. Only the host may connect (see isHost): games run in here too.
 * <pre>
 * {"cmd": "watch"}                                         the state, now and on every change
 * {"cmd": "running", "package": p}                         {"ok": true, "running": bool}
 * {"cmd": "prepare_launch", "package": p, "windowed": b}   before asking PCS for the game
 * {"cmd": "stop", "package": p}                            force-stops it
 * {"cmd": "restart_pcs"}                                   the stand-in then binds it again
 * </pre>
 * An answer is {"ok": true, ...} or {"ok": false, "error": why}. Recess's side is
 * src/recess/android/agent.py: a change that breaks it needs a new ro.recess.image.
 * Nothing may throw out of these threads: that restarts all of Android.
 */
final class HostLink {
    static final int PORT = 50052;

    // Waydroid shows the windows of this app only.
    private static final String ACTIVE_APPS = "waydroid.active_apps";
    // "1": our composer opens the next game as a plain window (hardware/waydroid).
    private static final String WINDOWED = "recess.windowed";

    private static final int MAX_CLIENTS = 8;
    private static final int MAX_LINE = 4096;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final long WATCHED_MS = 1_000;  // between two looks at Android
    private static final long UNWATCHED_MS = 15_000;  // only the idle signal needs them
    /** A watcher hears from us this often even with no change, so each side sees the other go. */
    private static final long REPEAT_MS = 10_000;
    private static final long RETRY_MS = 5_000;

    private final Context context;
    private final Games games;
    private final IdleSignal idle;
    private final Semaphore clients = new Semaphore(MAX_CLIENTS);

    private final Object lock = new Object();
    private String state;  // the last one read, as a line
    private int watchers;
    private boolean look = true;  // look at Android now, rather than at the next round
    private volatile boolean packagesChanged = true;
    private volatile boolean pcsReady;

    HostLink(Context context) {
        this.context = context;
        games = new Games(context);
        idle = new IdleSignal(context);
    }

    /** Once apps can be asked about (PHASE_THIRD_PARTY_APPS_CAN_START). */
    void start() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addDataScheme("package");
        context.registerReceiverAsUser(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                packagesChanged = true;
                lookNow();
            }
        }, UserHandle.ALL, filter, null, null);
        thread("state", this::follow);
        thread("link", this::listen);
    }

    /** Whether PCS has its control service: the last step of the boot Recess shows. */
    void setPcsReady(boolean ready) {
        pcsReady = ready;
        lookNow();
    }

    private void lookNow() {
        synchronized (lock) {
            look = true;
            lock.notifyAll();
        }
    }

    private static void thread(String name, Runnable body) {
        Thread thread = new Thread(() -> {
            try {
                body.run();
            } catch (Throwable t) {
                Log.e(StandInService.TAG, name + " thread failed", t);
            }
        }, StandInService.TAG + "." + name);
        thread.setDaemon(true);
        thread.start();
    }

    // --- the state ------------------------------------------------------------------------

    /** Reads Android's state over and over, and wakes the watchers when it changes. */
    private void follow() {
        List<Games.Game> installed = List.of();
        while (true) {
            try {
                if (packagesChanged) {
                    packagesChanged = false;  // first: a change during the reading counts
                    try {
                        installed = games.installed();
                    } catch (Throwable t) {
                        packagesChanged = true;
                        throw t;
                    }
                }
                Set<String> running = games.running(installed);
                boolean booted = "1".equals(SystemProperties.get("sys.boot_completed"));
                if (booted) idle.update(!running.isEmpty());
                String now = describe(installed, running, booted);
                synchronized (lock) {
                    if (!now.equals(state)) {
                        state = now;
                        lock.notifyAll();
                    }
                }
            } catch (Throwable t) {
                Log.e(StandInService.TAG, "reading Android's state failed", t);
            }
            synchronized (lock) {
                try {
                    if (!look) lock.wait(watchers > 0 ? WATCHED_MS : UNWATCHED_MS);
                } catch (InterruptedException e) {
                    return;
                }
                look = false;
            }
        }
    }

    private String describe(List<Games.Game> installed, Set<String> running, boolean booted)
            throws JSONException {
        JSONArray apps = new JSONArray();
        for (Games.Game game : installed) {
            apps.put(new JSONObject()
                    .put("package", game.pkg())
                    .put("version_code", game.versionCode())
                    .put("installed_ms", game.installedMs()));
        }
        return new JSONObject()
                .put("booted", booted)
                .put("pcs_ready", pcsReady)
                .put("native_bridge", SystemProperties.get("ro.dalvik.vm.native.bridge"))
                .put("abis", SystemProperties.get("ro.product.cpu.abilist"))
                .put("apps", apps)
                .put("running", new JSONArray(running))
                .toString();
    }

    // --- the connections ------------------------------------------------------------------

    private void listen() {
        while (true) {
            try (ServerSocket server = new ServerSocket(PORT)) {
                Log.i(StandInService.TAG, "listening for Recess on port " + PORT);
                while (true) accept(server.accept());
            } catch (IOException e) {
                Log.e(StandInService.TAG, "listening on port " + PORT + " failed", e);
            }
            try {
                Thread.sleep(RETRY_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void accept(Socket socket) {
        boolean accepted = false;
        try {
            if (!isHost(socket)) {
                Log.w(StandInService.TAG, "refused " + socket.getInetAddress());
            } else if (!clients.tryAcquire()) {
                Log.w(StandInService.TAG, "too many connections");
            } else {
                accepted = true;
                thread("client", () -> {
                    try (socket) {
                        serve(socket);
                    } catch (IOException e) {
                        // Recess went away.
                    } finally {
                        clients.release();
                    }
                });
            }
        } catch (Throwable t) {
            Log.e(StandInService.TAG, "accepting a connection failed", t);
            if (accepted) clients.release();
            accepted = false;
        }
        if (!accepted) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closed anyway
            }
        }
    }

    /**
     * Whether the other end is the host: on the network of the address it reached us at, and
     * not at that address itself. Apps in Android always come from one of Android's own
     * addresses, and Waydroid's bridge has nothing on it but Android and the host.
     */
    private static boolean isHost(Socket socket) throws IOException {
        InetAddress peer = socket.getInetAddress();
        InetAddress own = socket.getLocalAddress();
        if (!(peer instanceof Inet4Address) || !(own instanceof Inet4Address)) return false;
        if (peer.isLoopbackAddress() || NetworkInterface.getByInetAddress(peer) != null) {
            return false;
        }
        NetworkInterface network = NetworkInterface.getByInetAddress(own);
        if (network == null) return false;
        for (InterfaceAddress address : network.getInterfaceAddresses()) {
            if (!own.equals(address.getAddress())) continue;
            int mask = address.getNetworkPrefixLength() == 0
                    ? 0 : -1 << (32 - address.getNetworkPrefixLength());
            return (bits(peer) & mask) == (bits(own) & mask);
        }
        return false;
    }

    private static int bits(InetAddress address) {
        int bits = 0;
        for (byte b : address.getAddress()) bits = bits << 8 | (b & 0xff);
        return bits;
    }

    private void serve(Socket socket) throws IOException {
        socket.setSoTimeout(READ_TIMEOUT_MS);
        InputStream in = socket.getInputStream();
        OutputStream out = socket.getOutputStream();
        String line;
        while ((line = readLine(in)) != null) {
            JSONObject answer;
            boolean watch = false;
            try {
                JSONObject request = new JSONObject(line);
                watch = "watch".equals(request.getString("cmd"));
                answer = watch ? null : answer(request).put("ok", true);
            } catch (Throwable t) {
                Log.w(StandInService.TAG, "Recess's request failed: " + line, t);
                answer = failure(t);
            }
            if (watch) {
                watch(out);
                return;
            }
            send(out, answer.toString());
        }
    }

    private JSONObject answer(JSONObject request) throws Exception {
        JSONObject answer = new JSONObject();
        String cmd = request.getString("cmd");
        switch (cmd) {
            case "running": {
                String pkg = request.getString("package");
                Games.Game game = new Games.Game(pkg, 0, 0);
                return answer.put("running", !games.running(List.of(game)).isEmpty());
            }
            case "prepare_launch": {
                boolean windowed = request.getBoolean("windowed");
                SystemProperties.set(ACTIVE_APPS, request.getString("package"));
                SystemProperties.set(WINDOWED, windowed ? "1" : "0");
                // In a window, Android's display follows the window's size.
                if (windowed) {
                    WindowManagerGlobal.getWindowManagerService()
                            .clearForcedDisplaySize(Display.DEFAULT_DISPLAY);
                }
                return answer;
            }
            case "stop":
                games.stop(request.getString("package"));
                lookNow();
                return answer;
            case "restart_pcs":
                // The stand-in sees it disconnect, binds it again and hands everything over.
                context.getSystemService(ActivityManager.class)
                        .forceStopPackage(StandInService.PCS);
                return answer;
            default:
                throw new IllegalArgumentException("unknown command " + cmd);
        }
    }

    private static JSONObject failure(Throwable t) {
        try {
            return new JSONObject().put("ok", false).put("error", t.toString());
        } catch (JSONException e) {
            throw new IllegalStateException(e);  // can't happen: no such values in there
        }
    }

    /** Sends the state now, on every change, and every REPEAT_MS, until Recess goes away. */
    private void watch(OutputStream out) throws IOException {
        synchronized (lock) {
            watchers++;
        }
        lookNow();
        try {
            String sent = null;
            while (true) {
                String now;
                synchronized (lock) {
                    long until = System.nanoTime() + REPEAT_MS * 1_000_000;
                    while (state == null || state.equals(sent)) {
                        long left = (until - System.nanoTime()) / 1_000_000;
                        if (left <= 0 && state != null) break;
                        lock.wait(Math.max(left, 1));
                    }
                    now = state;
                }
                send(out, now);
                sent = now;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            synchronized (lock) {
                watchers--;
            }
        }
    }

    private static void send(OutputStream out, String line) throws IOException {
        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** One line, or null at the end. A longer one than any request ends the connection. */
    private static String readLine(InputStream in) throws IOException {
        byte[] line = new byte[MAX_LINE];
        int n = 0;
        int b;
        while ((b = in.read()) != '\n') {
            if (b < 0) return null;
            if (n == MAX_LINE) throw new IOException("line too long");
            line[n++] = (byte) b;
        }
        return new String(line, 0, n, StandardCharsets.UTF_8);
    }
}
