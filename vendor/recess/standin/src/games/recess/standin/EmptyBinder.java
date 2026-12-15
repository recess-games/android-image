package games.recess.standin;

import android.os.Binder;
import android.os.Parcel;
import android.util.Log;

/**
 * A binder that answers every call with an empty, successful reply ("no exception, nothing
 * returned"), and logs it.
 */
class EmptyBinder extends Binder {
    final String descriptor;

    EmptyBinder(String descriptor) {
        this.descriptor = descriptor;
        // Answers INTERFACE_TRANSACTION with this descriptor; there's no local interface.
        attachInterface(null, descriptor);
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
        try {
            if (code == INTERFACE_TRANSACTION || code == PING_TRANSACTION
                    || code == DUMP_TRANSACTION || code == SHELL_COMMAND_TRANSACTION) {
                return super.onTransact(code, data, reply, flags);
            }
            Log.i(StandInService.TAG, descriptor + " call " + code + " (" + data.dataSize()
                    + " bytes) from uid " + getCallingUid());
            if (reply != null) reply.writeNoException();  // null for one-way calls
            return true;
        } catch (Throwable t) {
            // Never let an exception out: this runs in system_server.
            Log.e(StandInService.TAG, descriptor + " call " + code + " failed", t);
            return false;
        }
    }
}
