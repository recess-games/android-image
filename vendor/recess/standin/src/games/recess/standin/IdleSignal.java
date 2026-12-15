package games.recess.standin;

import android.content.Context;
import android.content.Intent;
import android.os.UserHandle;
import android.util.Log;

/**
 * Tells Android it's idle while no game runs. Android otherwise counts as idle only once its
 * screen is off, and ours never turns off; the Play Store keeps its own and Play Services'
 * updates "pending" until then. The signal is the one of a charging dock: only the job scheduler
 * listens to it, and it works with the screen on. How long Android then waits is in overlay/
 * (config_jobSchedulerInactivityIdleThreshold).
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
        Intent intent = new Intent(now ? Intent.ACTION_DOCK_IDLE : Intent.ACTION_DOCK_ACTIVE)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND);
        context.sendBroadcastAsUser(intent, UserHandle.ALL);
        idle = now;
        Log.i(StandInService.TAG, now ? "no game running: idle" : "a game is running: not idle");
    }
}
