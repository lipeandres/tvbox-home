package local.tvbox.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

/** Makes this launcher the default Home again, from the box itself. */
class HomeFixer {
    static final String FIX = "pm disable-user --user 0 com.google.android.tvlauncher; "
        + "cmd package set-home-activity local.tvbox.home/.Home; "
        + "am start -a android.intent.action.MAIN -c android.intent.category.HOME";

    private static boolean running;

    static boolean isDefault(Context c) {
        ResolveInfo r = c.getPackageManager().resolveActivity(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return r != null && c.getPackageName().equals(r.activityInfo.packageName);
    }

    /** False after the user chose Google TV on purpose, so an update does not switch back. */
    static boolean wanted(Context c) {
        return c.getSharedPreferences("home", Context.MODE_PRIVATE).getBoolean("want_default", true);
    }

    static void setWanted(Context c, boolean wanted) {
        c.getSharedPreferences("home", Context.MODE_PRIVATE).edit().putBoolean("want_default", wanted).apply();
    }

    /** Call on the main thread. done (may be null) runs on the main thread when finished. */
    static synchronized void makeDefault(Context context, final Runnable done) {
        final Context c = context.getApplicationContext();
        if (running) { if (done != null) done.run(); return; }
        running = true;
        setWanted(c, true);
        final Handler ui = new Handler(Looper.getMainLooper());
        Toast.makeText(c, "Making this the default home\u2026 If asked, choose Always allow.", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            final String err = fix(c);
            ui.post(() -> {
                synchronized (HomeFixer.class) { running = false; }
                Toast.makeText(c, err == null ? "This is the default home again" : "Could not set default home: " + err,
                    Toast.LENGTH_LONG).show();
                if (done != null) done.run();
            });
        }).start();
    }

    /** Blocking. Returns null on success. USB debugging is put back the way it was (DGO needs it off). */
    private static String fix(Context c) {
        synchronized (LocalAdb.class) { return fixLocked(c); }
    }

    private static String fixLocked(Context c) {
        boolean wasOff = Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != 1;
        try {
            if (wasOff) Settings.Global.putInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 1);
            try (LocalAdb adb = connectRetrying(c)) {
                String out = adb.shell(FIX);
                return isDefault(c) ? null : out.trim();
            }
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        } finally {
            if (wasOff) {
                try { Settings.Global.putInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0); }
                catch (SecurityException e) { /* never turned on */ }
            }
        }
    }

    /** adbd takes a few seconds to listen after being switched on. */
    static LocalAdb connectRetrying(Context c) throws Exception {
        for (int i = 0; ; i++) {
            try { return LocalAdb.connect(c); }
            catch (java.net.ConnectException e) { if (i >= 10) throw e; Thread.sleep(1000); }
        }
    }
}
