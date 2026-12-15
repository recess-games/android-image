package games.recess.standin;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.UserHandle;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** The installed games, and the ones running. */
final class Games {
    /** An installed game. */
    record Game(String pkg, long versionCode, long installedMs) {}

    private static final String[] LAUNCHERS = {
        Intent.CATEGORY_LAUNCHER,
        Intent.CATEGORY_LEANBACK_LAUNCHER,
    };

    /**
     * The first reading comes before Android unlocks the user's storage. Until then it leaves out
     * activities that can't run yet, which is every game's, and nothing tells us to read again.
     */
    private static final int EVEN_LOCKED =
            PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;

    private final PackageManager pm;
    private final ActivityManager am;

    Games(Context context) {
        pm = context.getPackageManager();
        am = context.getSystemService(ActivityManager.class);
    }

    /**
     * Apps that something installed (so not what came with the image) and that have an icon to
     * open them, on the phone or the TV launcher. A game always has one; packages Google's apps
     * install in the background don't.
     */
    List<Game> installed() {
        Set<String> launchable = new HashSet<>();
        for (String category : LAUNCHERS) {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : pm.queryIntentActivitiesAsUser(
                    intent, EVEN_LOCKED, UserHandle.USER_SYSTEM)) {
                launchable.add(info.activityInfo.packageName);
            }
        }
        List<Game> games = new ArrayList<>();
        for (PackageInfo info : pm.getInstalledPackagesAsUser(0, UserHandle.USER_SYSTEM)) {
            if (isSystem(info.applicationInfo) || !launchable.contains(info.packageName)) continue;
            if (installer(info.packageName) == null) continue;
            games.add(new Game(info.packageName, info.getLongVersionCode(),
                    info.firstInstallTime));
        }
        return games;
    }

    /** The packages among `games` that have a process: their own, or an extra one (pkg:name). */
    Set<String> running(Collection<Game> games) {
        Set<String> processes = new HashSet<>();
        List<ActivityManager.RunningAppProcessInfo> infos = am.getRunningAppProcesses();
        if (infos != null) {
            for (ActivityManager.RunningAppProcessInfo info : infos) {
                processes.add(info.processName.split(":", 2)[0]);
            }
        }
        Set<String> running = new TreeSet<>();
        for (Game game : games) {
            if (processes.contains(game.pkg())) running.add(game.pkg());
        }
        return running;
    }

    /** Force-stops an app, unless it came with the image. */
    void stop(String pkg) throws PackageManager.NameNotFoundException {
        if (isSystem(pm.getApplicationInfo(pkg, 0))) {
            throw new IllegalArgumentException(pkg + " came with the image");
        }
        am.forceStopPackage(pkg);
        Log.i(StandInService.TAG, "stopped " + pkg);
    }

    private static boolean isSystem(ApplicationInfo app) {
        return (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    private String installer(String pkg) {
        try {
            return pm.getInstallSourceInfo(pkg).getInstallingPackageName();
        } catch (PackageManager.NameNotFoundException e) {
            return null;  // uninstalled meanwhile
        }
    }
}
