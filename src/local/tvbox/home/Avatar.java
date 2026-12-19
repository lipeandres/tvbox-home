package local.tvbox.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.provider.Settings;
import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The signed-in Google account's photo. Apps cannot read it, so it is taken from the profile that
 * Play services caches, through the box's own adb and su (userdebug build only).
 */
class Avatar {
    private static final String PROFILE =
        "/data/data/com.google.android.gms/files/managed/mdisync/0/profilesync/public/profile_info.pb";
    private static final Pattern URL = Pattern.compile("https://lh3\\.googleusercontent\\.com/[A-Za-z0-9/_\\-]+");
    private static final long EVERY_MS = 24 * 3600 * 1000L;

    static File file(Context c) { return new File(c.getFilesDir(), "avatar.png"); }

    static boolean due(SharedPreferences prefs) {
        return System.currentTimeMillis() - prefs.getLong("avatar_at", 0) > EVERY_MS;
    }

    /** Blocking. On failure the previous photo stays. */
    static boolean refresh(Context c) {
        // Counts failures too, so a box without su is not asked on every return Home.
        c.getSharedPreferences("home", Context.MODE_PRIVATE).edit()
            .putLong("avatar_at", System.currentTimeMillis()).apply();
        try {
            Matcher m = URL.matcher(readProfile(c));
            if (!m.find()) return false;
            File tmp = new File(c.getFilesDir(), "avatar.tmp");
            Wallpapers.download(m.group() + "=s176-c", tmp);
            return BitmapFactory.decodeFile(tmp.getPath()) != null && tmp.renameTo(file(c));
        } catch (Exception e) {
            return false;
        }
    }

    /** Puts USB debugging back the way it was (DGO needs it off). */
    private static String readProfile(Context c) throws Exception {
        synchronized (LocalAdb.class) {   // one user of the debugging switch at a time
            boolean wasOff = Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != 1;
            try {
                if (wasOff) Settings.Global.putInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 1);
                try (LocalAdb adb = HomeFixer.connectRetrying(c)) {
                    return adb.shell("su 0 cat " + PROFILE);
                }
            } finally {
                if (wasOff) Settings.Global.putInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0);
            }
        }
    }

    /** The photo cut to a circle, or null if there is none yet. */
    static Bitmap circle(Context c, int px) {
        Bitmap src = BitmapFactory.decodeFile(file(c).getPath());
        if (src == null) return null;
        Bitmap out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawCircle(px / 2f, px / 2f, px / 2f, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(src, null, new Rect(0, 0, px, px), paint);
        return out;
    }
}
