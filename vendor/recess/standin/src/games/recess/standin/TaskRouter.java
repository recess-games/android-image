package games.recess.standin;

import android.app.ActivityManager;
import android.app.ActivityTaskManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Parcel;
import android.os.Process;
import android.util.Log;

import java.util.List;

/**
 * Answers Waydroid's task service (hardware/waydroid, our fork), which looks this service up
 * instead of activity_task. Its transaction codes are taken as sent, and answered with
 * Android's own methods.
 * removeTask (a closed window) stops the task's whole app: removing only the task lets some games
 * start again.
 */
final class TaskRouter extends Binder {
    /** The service name: kTaskService in the task service's WaydroidTask.cpp. */
    static final String NAME = "recess.tasks";
    static final String DESCRIPTOR = "android.app.IActivityTaskManager";

    // What the task service sends: FIRST_CALL_TRANSACTION + n in its source
    // (interfaces/task/1.0/default/binder-interfaces/IActivityTaskManager.cpp).
    static final int SET_FOCUSED_TASK = FIRST_CALL_TRANSACTION + 20;  // (int) -> void
    static final int REMOVE_TASK = FIRST_CALL_TRANSACTION + 22;  // (int) -> boolean
    static final int REMOVE_ALL_VISIBLE_RECENT_TASKS = FIRST_CALL_TRANSACTION + 23;  // () -> void

    private static final int MAX_TASKS = 64;

    private final Context context;
    /** Stopping an app takes a while; the composer waits for the reply in its close handler. */
    private final Handler handler;

    TaskRouter(Context context) {
        this.context = context;
        HandlerThread thread = new HandlerThread(StandInService.TAG + ".tasks");
        thread.start();
        handler = new Handler(thread.getLooper());
        attachInterface(null, DESCRIPTOR);
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
        if (code == INTERFACE_TRANSACTION || code == PING_TRANSACTION
                || code == DUMP_TRANSACTION || code == SHELL_COMMAND_TRANSACTION) {
            try {
                return super.onTransact(code, data, reply, flags);
            } catch (Throwable t) {
                return false;
            }
        }
        if (code != SET_FOCUSED_TASK && code != REMOVE_TASK
                && code != REMOVE_ALL_VISIBLE_RECENT_TASKS) {
            Log.w(StandInService.TAG, NAME + ": unknown call " + code);
            return false;
        }
        // The task service runs as system. SELinux is off in Waydroid, so any app could find
        // this service: it mustn't be able to stop other apps through it.
        int uid = getCallingUid();
        if (uid != Process.SYSTEM_UID) {
            Log.w(StandInService.TAG, NAME + ": call " + code + " refused for uid " + uid);
            return fail(reply, new SecurityException(NAME + " is for the task service"));
        }
        long identity = clearCallingIdentity();  // act as system_server, not as the caller
        try {
            data.enforceInterface(DESCRIPTOR);
            switch (code) {
                case SET_FOCUSED_TASK:
                    ActivityTaskManager.getService().setFocusedTask(data.readInt());
                    reply.writeNoException();
                    return true;
                case REMOVE_TASK:
                    int task = data.readInt();
                    handler.post(() -> stopApp(task));
                    reply.writeNoException();
                    reply.writeBoolean(true);
                    return true;
                default:  // REMOVE_ALL_VISIBLE_RECENT_TASKS: the full-UI window was closed
                    ActivityTaskManager.getService().removeAllVisibleRecentTasks();
                    reply.writeNoException();
                    return true;
            }
        } catch (Throwable t) {
            // Never let an exception out: this runs in system_server.
            Log.e(StandInService.TAG, NAME + ": call " + code + " failed", t);
            return fail(reply, t);
        } finally {
            restoreCallingIdentity(identity);
        }
    }

    /** The reply the task service sees for a failed call: it logs it and goes on. */
    private static boolean fail(Parcel reply, Throwable t) {
        if (reply == null) return true;  // one-way: nobody to tell
        reply.setDataPosition(0);
        reply.setDataSize(0);
        reply.writeException(t instanceof SecurityException
                ? (SecurityException) t
                : new IllegalStateException(t.toString()));
        return true;
    }

    /** The window of `task` was closed: force-stop its app, or remove the task if it has none. */
    private void stopApp(int task) {
        try {
            String app = appOf(task);
            if (app == null) {
                Log.w(StandInService.TAG,
                        "window of task " + task + " closed; no app: removing it");
                ActivityTaskManager.getService().removeTask(task);
                return;
            }
            context.getSystemService(ActivityManager.class).forceStopPackage(app);
            Log.i(StandInService.TAG, "window of task " + task + " closed; stopped " + app);
        } catch (Throwable t) {
            Log.e(StandInService.TAG, "stopping the app of task " + task + " failed", t);
        }
    }

    @SuppressWarnings("deprecation")  // getRunningTasks: system_server sees every task
    private String appOf(int task) {
        ActivityManager am = context.getSystemService(ActivityManager.class);
        List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(MAX_TASKS);
        for (ActivityManager.RunningTaskInfo info : tasks) {
            if (info.taskId != task) continue;
            ComponentName app = info.baseActivity != null ? info.baseActivity
                    : info.baseIntent != null && info.baseIntent.getComponent() != null
                            ? info.baseIntent.getComponent()
                            : info.topActivity;
            return app != null ? app.getPackageName() : null;
        }
        return null;
    }
}
