package games.recess.standin;

import android.content.Context;
import android.content.Intent;
import android.os.UserHandle;
import android.util.Log;

import com.android.server.am.ActivityManagerService;

/**
 * Tells Android it's idle while no game runs. Android otherwise counts as idle only once its
 * screen is off, and ours never turns off; the Play Store keeps its own and Play Services'
 * updates "pending" until then. The signal is the one of a charging dock: only the job scheduler
 * listens to it, and it works with the screen on. Android would then still wait half an hour for
 * the user to come back; ours only comes back by starting a game, so a second signal, which
 * Android has for its tests, ends that wait at once.
 */
final class IdleSignal {
    private final Context context;
    private Boolean idle;  // null: nothing sent yet

    IdleSignal(Context context) {
        this.context = context;
    }

    void update(boolean gameRunning) {
        boolean now = !gameRunning;
        if (idle != null && idle == now) return;
        send(now ? Intent.ACTION_DOCK_IDLE : Intent.ACTION_DOCK_ACTIVE);
        if (now) send(ActivityManagerService.ACTION_TRIGGER_IDLE);  // ignored without the first
        idle = now;
        Log.i(StandInService.TAG, now ? "no game running: idle" : "a game is running: not idle");
    }

    private void send(String action) {
        context.sendBroadcastAsUser(new Intent(action).addFlags(
                Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND),
                UserHandle.ALL);
    }
}
