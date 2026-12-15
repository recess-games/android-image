package games.recess.standin;

import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Point;
import android.graphics.PointF;
import android.os.Binder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import android.view.IWindowManager;
import android.view.WindowManagerGlobal;

import java.io.File;
import java.util.Arrays;

/**
 * The IKiwiControlService PCS gets from the stand-in. The display calls set Android's forced
 * display size and density. The package calls (8, 12, 25) answer from the package manager, since
 * a null answer fails PCS's whole app list. 1 uninstalls a game. Every other call gets an empty reply.
 */
final class ControlService extends EmptyBinder {
    static final int UNINSTALL_PACKAGE = 1;  // package, nullable IntentSender for the outcome

    static final int SET_DISPLAY_SIZE = 9;  // width, height -> nullable Point (the size now)
    static final int SET_DISPLAY_DENSITY = 10;  // density
    static final int GET_DISPLAY_SIZE = 22;  // -> nullable Point
    static final int GET_DISPLAY_DENSITY = 23;  // -> int

    static final int GET_ASPECT_RATIO_LIMIT = 8;  // package -> nullable PointF (min, max)
    static final int GET_PACKAGE_ABI = 12;  // package -> string, "" for none
    static final int GET_PACKAGE_SIZE = 25;  // package -> long, bytes

    /** Android's user 0: forced densities are per user. */
    private static final int USER = 0;

    private final Context context;

    ControlService(Context context) {
        super(StandInService.CONTROL_SERVICE);
        this.context = context;
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
        if (code == UNINSTALL_PACKAGE) {
            return uninstall(data, reply);
        }
        if (code == GET_ASPECT_RATIO_LIMIT || code == GET_PACKAGE_ABI
                || code == GET_PACKAGE_SIZE) {
            return packageQuery(code, data, reply);
        }
        if (code != SET_DISPLAY_SIZE && code != SET_DISPLAY_DENSITY
                && code != GET_DISPLAY_SIZE && code != GET_DISPLAY_DENSITY) {
            return super.onTransact(code, data, reply, flags);
        }
        long identity = Binder.clearCallingIdentity();  // window manager calls as system_server
        try {
            data.enforceInterface(descriptor);
            int[] ints = new int[data.dataAvail() / 4];
            for (int i = 0; i < ints.length; i++) ints[i] = data.readInt();
            Log.i(StandInService.TAG, descriptor + " call " + code + " ints "
                    + Arrays.toString(ints));
            switch (code) {
                case SET_DISPLAY_SIZE: {
                    int[] v = values(ints, 2);
                    int display = displayOf(ints, 2);
                    if (v[0] > 0 && v[1] > 0) {
                        windowManager().setForcedDisplaySize(display, v[0], v[1]);
                    } else {
                        windowManager().clearForcedDisplaySize(display);
                    }
                    // PCS reads a Point back (DisplayControllerImpl.setDisplaySize): the size
                    // Android took, which may be clamped.
                    Point size = baseSize(display);
                    Log.i(StandInService.TAG, "display " + display + " size " + v[0] + "x" + v[1]
                            + " -> " + size.x + "x" + size.y);
                    reply.writeNoException();
                    reply.writeTypedObject(size, 0);
                    return true;
                }
                case SET_DISPLAY_DENSITY: {
                    int density = values(ints, 1)[0];
                    int display = displayOf(ints, 1);
                    if (density > 0) {
                        windowManager().setForcedDisplayDensityForUser(display, density, USER);
                    } else {
                        windowManager().clearForcedDisplayDensityForUser(display, USER);
                    }
                    Log.i(StandInService.TAG, "display " + display + " density " + density);
                    reply.writeNoException();
                    return true;
                }
                case GET_DISPLAY_SIZE: {
                    Point size = baseSize(displayOf(ints, 0));
                    reply.writeNoException();
                    reply.writeTypedObject(size, 0);  // nullable Point: present, then x, y
                    return true;
                }
                default: {  // GET_DISPLAY_DENSITY
                    int density = windowManager().getBaseDisplayDensity(displayOf(ints, 0));
                    reply.writeNoException();
                    reply.writeInt(density);
                    return true;
                }
            }
        } catch (Throwable t) {
            // Never let an exception out: this runs in system_server.
            Log.e(StandInService.TAG, descriptor + " call " + code + " failed", t);
            if (reply != null) {
                reply.setDataPosition(0);
                reply.setDataSize(0);
                reply.writeNoException();
            }
            return true;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /**
     * 1: as system_server, so Android asks nobody. The outcome goes to PCS's IntentSender, as
     * PackageInstaller reports it. What came with the image stays.
     */
    private boolean uninstall(Parcel data, Parcel reply) {
        long identity = Binder.clearCallingIdentity();
        String pkg = null;
        IntentSender status = null;
        try {
            data.enforceInterface(descriptor);
            pkg = data.readString();
            status = data.readTypedObject(IntentSender.CREATOR);
            PackageManager pm = context.getPackageManager();
            ApplicationInfo app = pm.getApplicationInfo(pkg, 0);
            if ((app.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                throw new IllegalArgumentException(pkg + " came with the image");
            }
            Log.i(StandInService.TAG, "uninstalling " + pkg);
            pm.getPackageInstaller().uninstall(pkg, status);
        } catch (Throwable t) {
            Log.e(StandInService.TAG, "uninstalling " + pkg + " failed", t);
            reportFailure(pkg, status, String.valueOf(t.getMessage()));
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        if (reply != null) reply.writeNoException();
        return true;
    }

    private void reportFailure(String pkg, IntentSender status, String why) {
        if (status == null) return;
        try {
            status.sendIntent(context, 0, new Intent()
                    .putExtra(PackageInstaller.EXTRA_PACKAGE_NAME, pkg)
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    .putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, why), null, null);
        } catch (Throwable t) {
            Log.e(StandInService.TAG, "reporting it to PCS failed", t);
        }
    }

    /** 8, 12 and 25: one package name in, a fact about the package out. */
    private boolean packageQuery(int code, Parcel data, Parcel reply) {
        long identity = Binder.clearCallingIdentity();
        try {
            data.enforceInterface(descriptor);
            String pkg = data.readString();
            PackageManager pm = context.getPackageManager();
            ApplicationInfo app = pm.getApplicationInfo(pkg, 0);
            switch (code) {
                case GET_ASPECT_RATIO_LIMIT: {
                    // The main activity's limits, as Android applies them; 0 where there's none.
                    PointF limit = aspectRatioLimit(pm, pkg);
                    Log.i(StandInService.TAG, pkg + " aspect ratio " + limit.x + ".." + limit.y);
                    reply.writeNoException();
                    reply.writeTypedObject(limit, 0);
                    break;
                }
                case GET_PACKAGE_ABI: {
                    String abi = app.primaryCpuAbi;
                    Log.i(StandInService.TAG, pkg + " abi " + abi);
                    reply.writeNoException();
                    reply.writeString(abi != null ? abi : "");
                    break;
                }
                default: {  // GET_PACKAGE_SIZE: the installed APKs
                    long size = new File(app.sourceDir).length();
                    if (app.splitSourceDirs != null) {
                        for (String split : app.splitSourceDirs) size += new File(split).length();
                    }
                    Log.i(StandInService.TAG, pkg + " size " + size);
                    reply.writeNoException();
                    reply.writeLong(size);
                }
            }
        } catch (Throwable t) {
            // Answers PCS copes with, rather than the nulls that fail its list.
            Log.e(StandInService.TAG, descriptor + " call " + code + " failed", t);
            reply.setDataPosition(0);
            reply.setDataSize(0);
            reply.writeNoException();
            if (code == GET_ASPECT_RATIO_LIMIT) reply.writeTypedObject(new PointF(), 0);
            else if (code == GET_PACKAGE_ABI) reply.writeString("");
            else reply.writeLong(0);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return true;
    }

    /** The limits of the package's launcher activity. */
    private static PointF aspectRatioLimit(PackageManager pm, String pkg) {
        Intent launch = pm.getLaunchIntentForPackage(pkg);
        if (launch == null) launch = pm.getLeanbackLaunchIntentForPackage(pkg);
        ResolveInfo info = launch != null ? pm.resolveActivity(launch, 0) : null;
        if (info == null || info.activityInfo == null) return new PointF();
        ActivityInfo activity = info.activityInfo;
        return new PointF(activity.getMinAspectRatio(), activity.getMaxAspectRatio());
    }

    /** Android's display size now: the forced one if set. */
    private static Point baseSize(int display) throws RemoteException {
        Point size = new Point();
        windowManager().getBaseDisplaySize(display, size);
        return size;
    }

    /** The last `n` ints: the call's values. Missing ones read as 0. */
    private static int[] values(int[] ints, int n) {
        int[] v = new int[n];
        for (int i = 0; i < n && i < ints.length; i++) v[n - 1 - i] = ints[ints.length - 1 - i];
        return v;
    }

    /** The display id: the int before the `n` values when there is one, else display 0. */
    private static int displayOf(int[] ints, int n) {
        return ints.length > n ? ints[ints.length - n - 1] : 0;
    }

    private static IWindowManager windowManager() {
        return WindowManagerGlobal.getWindowManagerService();
    }
}
