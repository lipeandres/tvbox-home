package local.tvbox.home;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;

/** Self-update from the latest GitHub release (tag vN = versionCode N, first .apk asset). */
class Updater {
    static final String API = "https://api.github.com/repos/lipeandres/tvbox-home/releases/latest";

    static class Release { int code; String name; String url; }

    static int current(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; }
        catch (Exception e) { return 0; }
    }

    static String currentName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    /** Blocking; off the main thread. Null if the release cannot be read. */
    static Release latest() {
        try {
            JSONObject o = new JSONObject(Wallpapers.readUrl(API));
            String tag = o.getString("tag_name");
            JSONArray as = o.getJSONArray("assets");
            for (int i = 0; i < as.length(); i++) {
                JSONObject a = as.getJSONObject(i);
                if (!a.getString("name").endsWith(".apk")) continue;
                Release r = new Release();
                r.name = tag;
                r.code = Integer.parseInt(tag.replaceAll("[^0-9]", ""));
                r.url = a.getString("browser_download_url");
                return r;
            }
        } catch (Exception e) { /* offline, rate limited, no release */ }
        return null;
    }

    /** Blocking. Downloads and hands the APK to PackageInstaller; the system then asks to confirm. */
    static void install(Context c, Release r) throws IOException {
        File apk = new File(c.getCacheDir(), "update.apk");
        Wallpapers.download(r.url, apk);
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id);
             InputStream in = new FileInputStream(apk);
             OutputStream out = s.openWrite("update", 0, apk.length())) {
            byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            s.fsync(out);
            out.close();
            Intent i = new Intent(c, UpdateReceiver.class).setPackage(c.getPackageName());
            PendingIntent pend = PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            s.commit(pend.getIntentSender());
        }
    }
}
