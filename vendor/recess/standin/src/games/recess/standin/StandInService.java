package games.recess.standin;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.UserHandle;
import android.util.Log;

import com.android.server.SystemService;

/**
 * Stands in, inside system_server, for the parts of the official framework ("Kiwi") that PCS
 * needs. Listed in config_deviceSpecificSystemServices.
 * <ul>
 * <li>Publishes input_mapping_service (empty replies) and recess.tasks (TaskRouter).</li>
 * <li>Once boot completes: binds PCS's PcsUserService and hands PCS its IKiwiControlService, then
 *     starts DatagramRoutingService and EventsService, as Kiwi does.</li>
 * <li>Answers Recess on the host (HostLink), and tells Android when it's idle (IdleSignal).</li>
 * </ul>
 * Nothing may throw out of a system_server callback: that restarts all of Android.
 */
public class StandInService extends SystemService {
    static final String TAG = "RecessStandIn";

    static final String PCS = "com.google.android.apps.play.battlestar.playclientservice";
    static final String PCS_USER_SERVICE = PCS + ".users.service.PcsUserService";
    static final String[] PCS_SERVICES = {
        PCS + ".datagramroutingservice.DatagramRoutingService",
        PCS + ".events.EventsService",
    };
    static final String DISPATCHER = PCS + ".dispatcher.IPlayClientServiceDispatcher";
    /** IPlayClientServiceDispatcher.setControlService. */
    static final int SET_CONTROL_SERVICE = IBinder.FIRST_CALL_TRANSACTION;  // 1
    static final String CONTROL_SERVICE =
            "com.android.server.kiwi.control_service.IKiwiControlService";
    static final String INPUT_MAPPING =
            "com.google.android.libraries.play.hpe.IInputMappingService";

    static final long REBIND_DELAY_MS = 2_000;
    /** On the first boot with fresh data PCS is "not found" for a few seconds after boot. */
    static final long BIND_RETRY_MS = 2_000;
    static final long START_RETRY_MS = 2_000;
    static final int START_TRIES = 30;

    private final EmptyBinder controlService;
    /** One instance, so a pending (re)bind can be cancelled: see rebind(). */
    private final Runnable bindTask = this::bindPcs;
    private Handler handler;
    private volatile HostLink link;

    public StandInService(Context context) {
        super(context);
        controlService = new ControlService(context);
    }

    @Override
    public void onStart() {
        try {
            publishBinderService("input_mapping_service", new EmptyBinder(INPUT_MAPPING));
            Log.i(TAG, "started; published input_mapping_service");
        } catch (Throwable t) {
            Log.e(TAG, "onStart failed", t);
        }
        try {  // on its own: a failure here mustn't cost PCS its services
            publishBinderService(TaskRouter.NAME, new TaskRouter(getContext()));
            Log.i(TAG, "published " + TaskRouter.NAME);
        } catch (Throwable t) {
            Log.e(TAG, "publishing " + TaskRouter.NAME + " failed", t);
        }
    }

    @Override
    public void onBootPhase(int phase) {
        if (phase == PHASE_THIRD_PARTY_APPS_CAN_START) {
            try {
                HostLink started = new HostLink(getContext());
                started.start();
                link = started;
            } catch (Throwable t) {  // on its own: PCS still gets its services
                Log.e(TAG, "starting the link to Recess failed", t);
            }
        }
        if (phase != PHASE_BOOT_COMPLETED) return;
        try {
            // Our own thread: system_server's main thread must never block, and binder calls
            // into apps do.
            HandlerThread thread = new HandlerThread(TAG);
            thread.start();
            handler = new Handler(thread.getLooper());
            handler.post(bindTask);
        } catch (Throwable t) {
            Log.e(TAG, "onBootPhase failed", t);
        }
    }

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder dispatcher) {
            handler.post(() -> handOver(dispatcher));
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            // PCS died or was restarted (by Recess, by an update): every new PCS
            // process needs the control service handed over again.
            Log.w(TAG, "PCS disconnected; binding again");
            rebind();
        }

        @Override
        public void onBindingDied(ComponentName name) {
            Log.w(TAG, "PCS binding died; binding again");
            rebind();
        }
    };

    /** IPlayClientServiceDispatcher.setControlService(controlService). */
    private void handOver(IBinder dispatcher) {
        // system_server warns about blocking calls into apps unless the proxy is marked.
        Binder.allowBlocking(dispatcher);
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DISPATCHER);
            data.writeStrongBinder(controlService);
            dispatcher.transact(SET_CONTROL_SERVICE, data, reply, 0);
            reply.readException();
            Log.i(TAG, "PCS bound; control service handed over");
            if (link != null) link.setPcsReady(true);
        } catch (Throwable t) {
            Log.e(TAG, "setControlService failed", t);
            return;
        } finally {
            data.recycle();
            reply.recycle();
        }
        for (String service : PCS_SERVICES) startPcsService(service, 1);
    }

    /** Context.startServiceAsUser for user 0; retried while the service is "not found". */
    private void startPcsService(String service, int attempt) {
        ComponentName started = null;
        try {
            Intent intent = new Intent().setComponent(new ComponentName(PCS, service));
            started = getContext().startServiceAsUser(intent, UserHandle.SYSTEM);
        } catch (Throwable t) {
            Log.e(TAG, "starting " + service + " failed", t);
        }
        Log.i(TAG, "start " + service + ": " + (started != null));
        if (started == null && attempt < START_TRIES) {
            handler.postDelayed(() -> startPcsService(service, attempt + 1), START_RETRY_MS);
        }
    }

    private void bindPcs() {
        boolean bound = false;
        try {
            Intent intent = new Intent().setComponent(new ComponentName(PCS, PCS_USER_SERVICE));
            bound = getContext().bindServiceAsUser(intent, connection,
                    Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT, UserHandle.SYSTEM);
        } catch (Throwable t) {
            Log.e(TAG, "binding PCS failed", t);
        }
        Log.i(TAG, "bind " + PCS_USER_SERVICE + ": " + bound);
        // Not there until `recess android setup` adds it.
        if (!bound) handler.postDelayed(bindTask, BIND_RETRY_MS);
    }

    /**
     * A stopped PCS fires both onServiceDisconnected and onBindingDied: cancel the rebind the
     * first one scheduled, so PCS is bound (and gets the control service) once.
     */
    private void rebind() {
        if (link != null) link.setPcsReady(false);
        try {
            getContext().unbindService(connection);
        } catch (Throwable ignored) {
            // already unbound
        }
        handler.removeCallbacks(bindTask);
        handler.postDelayed(bindTask, REBIND_DELAY_MS);
    }
}
